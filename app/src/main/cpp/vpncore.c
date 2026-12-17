/*
 * Tally native core.
 *
 * Bridges the TUN file descriptor handed out by Android's VpnService to the
 * zdtun library. zdtun terminates the TCP/UDP/ICMP flows coming from the apps
 * and re-opens them as ordinary sockets on the real network. Those sockets are
 * exempted from the VPN with VpnService.protect(), otherwise their traffic
 * would loop back into the TUN.
 *
 * Every IP packet that crosses the TUN is counted (IP header included):
 *   tx = device -> network (upload), rx = network -> device (download).
 *
 * Blocking: a block mode (none, soft = allow-list, hard = everything) is applied to new
 * flows in on_connection_open and to open flows by a sweep that closes them.
 *
 * Threading: nativeRun() blocks on the calling (Kotlin) thread and runs the
 * whole packet loop there, so the zdtun callbacks can use that thread's JNIEnv.
 * nativeStop(), nativeReset() and nativeReadCounters() may be called from any
 * other thread.
 */

#include <jni.h>
#include <arpa/inet.h>
#include <errno.h>
#include <poll.h>
#include <pthread.h>
#include <signal.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/select.h>
#include <time.h>
#include <unistd.h>

#ifdef ANDROID
#include <android/log.h>
#endif

// zdtun.h defines the macros log() and error(), keep it after the system headers.
#include "zdtun/zdtun.h"

#ifdef ANDROID
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "tally", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "tally", __VA_ARGS__)
#else
#define LOGI(...) do { fprintf(stderr, "[tally] " __VA_ARGS__); fputc('\n', stderr); } while (0)
#define LOGE LOGI
#endif

#define PKT_BUF_SIZE 65536
#define MAX_PKTS_PER_ROUND 32
#define PURGE_INTERVAL_SEC 1

typedef struct {
    zdtun_t *tun;
    int tun_fd;
    JNIEnv *env;            // only valid on the thread running nativeRun()
    jobject service;        // the VpnService instance, used for protect()
    jmethodID protect_mid;
    jmethodID uid_mid;      // TallyVpnService.resolveUid(), NULL when not found
    jmethodID uid6_mid;     // TallyVpnService.resolveUid6() for IPv6 flows, NULL when not found
} core_ctx_t;

// Block modes, keep in sync with BlockMode in Kotlin.
#define BLOCK_NONE 0
#define BLOCK_SOFT 1      // everything is dropped except the allowed apps (and DNS)
#define BLOCK_HARD 2        // everything is dropped

#define MAX_ALLOWED_UIDS 1024

static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;
static int g_stop_fd = -1;                 // write end of the stop pipe while a session runs
static atomic_int g_stop_requested;
static atomic_ullong g_tx_bytes;
static atomic_ullong g_rx_bytes;
static atomic_int g_conns;
static atomic_int g_block_mode;
static atomic_int g_sweep_pending;         // set when the policy changed, open flows must be re-checked
static pthread_mutex_t g_uid_lock = PTHREAD_MUTEX_INITIALIZER;
static int g_allowed_uids[MAX_ALLOWED_UIDS];
static int g_allowed_count;

/* ******************************************************* */
/* zdtun callbacks                                         */
/* ******************************************************* */

// Called by zdtun to deliver a packet to the apps (through the TUN).
static int cb_send_client(zdtun_t *tun, zdtun_pkt_t *pkt, const zdtun_conn_t *conn) {
    core_ctx_t *ctx = (core_ctx_t *) zdtun_userdata(tun);

    for (;;) {
        ssize_t n = write(ctx->tun_fd, pkt->buf, pkt->len);

        // A TUN write is all-or-nothing, there are no partial writes.
        if (n == (ssize_t) pkt->len)
            return 0;

        if (n < 0 && errno == EINTR)
            continue;

        if (n < 0 && errno == EAGAIN) {
            struct pollfd pfd = { .fd = ctx->tun_fd, .events = POLLOUT };
            if (poll(&pfd, 1, 100) > 0)
                continue;
        }

        return -1;
    }
}
static int conn_uid(const zdtun_conn_t *conn);

// ---------------------------------------------------------------- per-app counters

// Bytes per owner uid since the last drain. A slot is taken on first use and freed
// again by the drain, so the table only holds the uids active in the last interval.
#define MAX_UID_SLOTS 512

typedef struct {
    int uid;
    unsigned long long tx;
    unsigned long long rx;
} uid_slot_t;

static pthread_mutex_t g_stats_lock = PTHREAD_MUTEX_INITIALIZER;
static uid_slot_t g_slots[MAX_UID_SLOTS];
static int g_slot_count = 0;

static void count_uid(int uid, uint8_t to_zdtun, unsigned long long len) {
    pthread_mutex_lock(&g_stats_lock);

    int i;
    for (i = 0; i < g_slot_count; i++)
        if (g_slots[i].uid == uid)
            break;

    // Table full: charge the unknown bucket (-1) instead of losing the bytes.
    if (i == g_slot_count && g_slot_count >= MAX_UID_SLOTS) {
        uid = -1;
        for (i = 0; i < g_slot_count; i++)
            if (g_slots[i].uid == uid)
                break;
        if (i == g_slot_count)
            i = g_slot_count - 1; // cannot happen in practice, keep the bytes somewhere
    }

    if (i == g_slot_count) {
        g_slots[i].uid = uid;
        g_slots[i].tx = 0;
        g_slots[i].rx = 0;
        g_slot_count++;
    }

    if (to_zdtun)
        g_slots[i].tx += len;
    else
        g_slots[i].rx += len;

    pthread_mutex_unlock(&g_stats_lock);
}

// Called for every packet exchanged between the TUN and zdtun.
static void cb_account_packet(zdtun_t *tun, const zdtun_pkt_t *pkt, uint8_t to_zdtun,
                              const zdtun_conn_t *conn) {
    if (to_zdtun)
        atomic_fetch_add_explicit(&g_tx_bytes, (unsigned long long) pkt->len, memory_order_relaxed);
    else
        atomic_fetch_add_explicit(&g_rx_bytes, (unsigned long long) pkt->len, memory_order_relaxed);

    count_uid(conn != NULL ? conn_uid(conn) : -1, to_zdtun, (unsigned long long) pkt->len);
}

// Called right after socket() and before connect(): exempt the socket from the VPN.
static void cb_socket_open(zdtun_t *tun, socket_t sock) {
    core_ctx_t *ctx = (core_ctx_t *) zdtun_userdata(tun);
    JNIEnv *env = ctx->env;

    jboolean ok = (*env)->CallBooleanMethod(env, ctx->service, ctx->protect_mid, (jint) sock);

    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        ok = JNI_FALSE;
    }

    if (!ok)
        LOGE("VpnService.protect(%d) failed, traffic of this socket may loop", (int) sock);
}

/* ******************************************************* */
/* Blocking policy                                         */
/* ******************************************************* */

static int uid_allowed(int uid) {
    int found = 0;

    pthread_mutex_lock(&g_uid_lock);
    for (int i = 0; i < g_allowed_count; i++) {
        if (g_allowed_uids[i] == uid) {
            found = 1;
            break;
        }
    }
    pthread_mutex_unlock(&g_uid_lock);

    return found;
}

// The owner uid of a flow is stored in the zdtun connection as uid + 2,
// so that a NULL user data (never set) reads back as "unknown" (-1).
static int conn_uid(const zdtun_conn_t *conn) {
    return (int) ((intptr_t) zdtun_conn_get_userdata(conn)) - 2;
}

// Asks Android which app owns this flow (ConnectivityManager.getConnectionOwnerUid).
// Returns -1 when it cannot be determined. Only TCP/UDP flows can be resolved.
static int lookup_uid(core_ctx_t *ctx, const zdtun_5tuple_t *t) {
    if (t->ipproto != IPPROTO_TCP && t->ipproto != IPPROTO_UDP)
        return -1;

    if (t->ipver == 6) {
        if (ctx->uid6_mid == NULL)
            return -1;

        // Copy by value, the tuple is a packed struct.
        struct in6_addr src6 = t->src_ip.ip6;
        struct in6_addr dst6 = t->dst_ip.ip6;
        JNIEnv *env6 = ctx->env;

        jbyteArray src_arr = (*env6)->NewByteArray(env6, 16);
        jbyteArray dst_arr = (*env6)->NewByteArray(env6, 16);
        if (src_arr == NULL || dst_arr == NULL) {
            (*env6)->ExceptionClear(env6);
            return -1;
        }
        (*env6)->SetByteArrayRegion(env6, src_arr, 0, 16, (const jbyte *) &src6);
        (*env6)->SetByteArrayRegion(env6, dst_arr, 0, 16, (const jbyte *) &dst6);

        jint uid6 = (*env6)->CallIntMethod(env6, ctx->service, ctx->uid6_mid,
                                           (jint) t->ipproto,
                                           src_arr, (jint) ntohs(t->src_port),
                                           dst_arr, (jint) ntohs(t->dst_port));
        (*env6)->DeleteLocalRef(env6, src_arr);
        (*env6)->DeleteLocalRef(env6, dst_arr);

        if ((*env6)->ExceptionCheck(env6)) {
            (*env6)->ExceptionClear(env6);
            return -1;
        }
        return (int) uid6;
    }

    if (ctx->uid_mid == NULL || t->ipver != 4)
        return -1;

    // Read by value: the tuple is a packed struct, taking member addresses is not safe.
    uint32_t src_raw = t->src_ip.ip4;
    uint32_t dst_raw = t->dst_ip.ip4;
    JNIEnv *env = ctx->env;

    // The raw value holds the address bytes in network order, on a little endian CPU
    // a byte swap turns it into the usual "a.b.c.d" = a<<24|b<<16|c<<8|d integer.
    jint uid = (*env)->CallIntMethod(env, ctx->service, ctx->uid_mid,
                                     (jint) t->ipproto,
                                     (jint) __builtin_bswap32(src_raw), (jint) ntohs(t->src_port),
                                     (jint) __builtin_bswap32(dst_raw), (jint) ntohs(t->dst_port));

    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return -1;
    }

    return (int) uid;
}

// 1 if the traffic of this flow has to be dropped under the given mode.
static int must_block(int mode, int uid, const zdtun_5tuple_t *t) {
    if (mode == BLOCK_HARD)
        return 1;

    if (mode != BLOCK_SOFT)
        return 0;

    // Name resolution stays open (plain DNS and DNS over TLS), without it the allowed
    // apps could not find their servers. Its volume is negligible.
    uint16_t dport = ntohs(t->dst_port);
    if (t->ipproto != IPPROTO_ICMP && (dport == 53 || dport == 853))
        return 0;

    return !(uid >= 0 && uid_allowed(uid));
}

static int cb_connection_open(zdtun_t *tun, zdtun_conn_t *conn) {
    core_ctx_t *ctx = (core_ctx_t *) zdtun_userdata(tun);
    int mode = atomic_load(&g_block_mode);

    // Hard block: no reason to even look who it is.
    if (mode == BLOCK_HARD)
        return 1;

    const zdtun_5tuple_t *t = zdtun_conn_get_5tuple(conn);
    int uid = lookup_uid(ctx, t);

    // Remembered, so that open flows can be re-checked when the policy changes.
    zdtun_conn_set_userdata(conn, (void *) (intptr_t) (uid + 2));

    if (must_block(mode, uid, t))
        return 1; // 1 = drop the connection, nothing is forwarded or counted

    atomic_fetch_add_explicit(&g_conns, 1, memory_order_relaxed);
    return 0;
}

static void cb_connection_close(zdtun_t *tun, const zdtun_conn_t *conn) {
    atomic_fetch_sub_explicit(&g_conns, 1, memory_order_relaxed);
}

// Closes the open flows that the current policy no longer allows. zdtun answers the
// client with a TCP RST, so the apps fail fast instead of hanging on dead sockets.
static int sweep_iter(zdtun_t *tun, const zdtun_conn_t *conn, void *arg) {
    int mode = *(int *) arg;

    if (must_block(mode, conn_uid(conn), zdtun_conn_get_5tuple(conn)))
        zdtun_conn_close(tun, (zdtun_conn_t *) conn, CONN_STATUS_CLOSED);

    return 0; // keep iterating
}

/* ******************************************************* */
/* Packet loop helpers                                     */
/* ******************************************************* */

// Reads up to MAX_PKTS_PER_ROUND packets from the TUN and hands them to zdtun.
// Returns 0 normally, 1 if the TUN is gone (VPN revoked or closed).
static int pump_tun(core_ctx_t *ctx, char *buf) {
    for (int i = 0; i < MAX_PKTS_PER_ROUND; i++) {
        ssize_t n = read(ctx->tun_fd, buf, PKT_BUF_SIZE);

        if (n < 0) {
            if (errno == EINTR)
                continue;
            if (errno == EAGAIN)
                return 0;

            LOGE("TUN read failed: errno %d", errno);
            return 1;
        }

        if (n == 0)
            return 1;

        zdtun_easy_forward(ctx->tun, buf, (int) n);

        // Stop when nothing else is queued, a blocking read() would stall the loop.
        struct pollfd pfd = { .fd = ctx->tun_fd, .events = POLLIN };
        if (poll(&pfd, 1, 0) <= 0)
            return 0;
    }

    return 0;
}

// One non-blocking select over zdtun's own sockets. Used after forwarding
// packets, because that may open or close sockets and make an older fd_set stale.
static void poll_zdtun(zdtun_t *tun) {
    fd_set rd, wr;
    int max_fd = 0;
    struct timeval tv = { 0, 0 };

    zdtun_fds(tun, &max_fd, &rd, &wr);

    if (select(max_fd + 1, &rd, &wr, NULL, &tv) > 0)
        zdtun_handle_fd(tun, &rd, &wr);
}

/* ******************************************************* */
/* JNI entry points (class com.snefee.tally.vpn.VpnEngine)      */
/* ******************************************************* */

JNIEXPORT jint JNICALL
Java_com_snefee_tally_vpn_VpnEngine_nativeRun(JNIEnv *env, jobject thiz, jobject service,
                                         jint tun_fd, jint mtu) {
    core_ctx_t ctx;
    zdtun_callbacks_t callbacks;
    struct timespec last_purge, now;
    int stop_pipe[2] = { -1, -1 };
    char *buf = NULL;
    int result = 0;
    int running = 1;

    memset(&ctx, 0, sizeof(ctx));
    ctx.tun_fd = tun_fd;
    ctx.env = env;
    ctx.service = service;

    jclass cls = (*env)->GetObjectClass(env, service);
    ctx.protect_mid = (*env)->GetMethodID(env, cls, "protect", "(I)Z");

    if (ctx.protect_mid == NULL) {
        (*env)->ExceptionClear(env);
        LOGE("VpnService.protect(int) not found");
        return -1;
    }

    ctx.uid_mid = (*env)->GetMethodID(env, cls, "resolveUid", "(IIIII)I");
    if (ctx.uid_mid == NULL) {
        // Not fatal: only the soft limiter needs it, and it will block everything but DNS.
        (*env)->ExceptionClear(env);
        LOGE("resolveUid(IIIII)I not found, per-app rules will not work");
    }

    // Same for IPv6 flows: without it they are unattributed (and dropped by the soft limiter).
    ctx.uid6_mid = (*env)->GetMethodID(env, cls, "resolveUid6", "(I[BI[BI)I");
    if (ctx.uid6_mid == NULL) {
        (*env)->ExceptionClear(env);
        LOGE("resolveUid6(I[BI[BI)I not found, IPv6 flows cannot be attributed");
    }

    (*env)->DeleteLocalRef(env, cls);

    if (pipe(stop_pipe) != 0) {
        LOGE("pipe() failed: errno %d", errno);
        return -2;
    }

    // Writing to a closed socket must not kill the process.
    signal(SIGPIPE, SIG_IGN);

    memset(&callbacks, 0, sizeof(callbacks));
    callbacks.send_client = cb_send_client;
    callbacks.account_packet = cb_account_packet;
    callbacks.on_socket_open = cb_socket_open;
    callbacks.on_connection_open = cb_connection_open;
    callbacks.on_connection_close = cb_connection_close;

    ctx.tun = zdtun_init(&callbacks, &ctx);
    if (ctx.tun == NULL) {
        LOGE("zdtun_init failed");
        result = -3;
        goto cleanup_pipe;
    }

    zdtun_set_mtu(ctx.tun, mtu);

    buf = (char *) malloc(PKT_BUF_SIZE);
    if (buf == NULL) {
        result = -4;
        goto cleanup_tun;
    }

    pthread_mutex_lock(&g_lock);
    g_stop_fd = stop_pipe[1];
    pthread_mutex_unlock(&g_lock);

    clock_gettime(CLOCK_MONOTONIC, &last_purge);
    LOGI("packet loop started (tun fd %d, mtu %d)", tun_fd, mtu);

    while (running && !atomic_load(&g_stop_requested)) {
        fd_set rd, wr;
        int max_fd = 0;
        struct timeval tv = { .tv_sec = 1, .tv_usec = 0 };

        zdtun_fds(ctx.tun, &max_fd, &rd, &wr);
        FD_SET(tun_fd, &rd);
        FD_SET(stop_pipe[0], &rd);
        if (tun_fd > max_fd)
            max_fd = tun_fd;
        if (stop_pipe[0] > max_fd)
            max_fd = stop_pipe[0];

        int ready = select(max_fd + 1, &rd, &wr, NULL, &tv);

        if (ready < 0) {
            if (errno == EINTR)
                continue;

            LOGE("select failed: errno %d", errno);
            result = -5;
            break;
        }

        if (ready > 0) {
            if (FD_ISSET(stop_pipe[0], &rd))
                break;

            if (FD_ISSET(tun_fd, &rd)) {
                if (pump_tun(&ctx, buf) != 0) {
                    running = 0;
                } else {
                    poll_zdtun(ctx.tun);
                }
            } else {
                zdtun_handle_fd(ctx.tun, &rd, &wr);
            }
        }

        if (atomic_exchange(&g_sweep_pending, 0)) {
            int mode = atomic_load(&g_block_mode);
            if (mode != BLOCK_NONE)
                zdtun_iter_connections(ctx.tun, sweep_iter, &mode);
        }

        clock_gettime(CLOCK_MONOTONIC, &now);
        if (now.tv_sec - last_purge.tv_sec >= PURGE_INTERVAL_SEC) {
            zdtun_purge_expired(ctx.tun);
            last_purge = now;
        }
    }

    LOGI("packet loop stopped (result %d)", result);

    pthread_mutex_lock(&g_lock);
    g_stop_fd = -1;
    pthread_mutex_unlock(&g_lock);

    free(buf);

cleanup_tun:
    zdtun_finalize(ctx.tun);

cleanup_pipe:
    close(stop_pipe[0]);
    close(stop_pipe[1]);

    return result;
}

// Asks the packet loop to exit. Safe to call at any time, also before nativeRun().
JNIEXPORT void JNICALL
Java_com_snefee_tally_vpn_VpnEngine_nativeStop(JNIEnv *env, jobject thiz) {
    atomic_store(&g_stop_requested, 1);

    pthread_mutex_lock(&g_lock);
    if (g_stop_fd >= 0) {
        char c = 1;
        ssize_t r = write(g_stop_fd, &c, 1);
        (void) r;
    }
    pthread_mutex_unlock(&g_lock);
}

// Zeroes the counters and clears a pending stop request. Call before nativeRun().
JNIEXPORT void JNICALL
Java_com_snefee_tally_vpn_VpnEngine_nativeReset(JNIEnv *env, jobject thiz) {
    atomic_store(&g_stop_requested, 0);
    atomic_store(&g_tx_bytes, 0);
    atomic_store(&g_rx_bytes, 0);
    atomic_store(&g_conns, 0);
    atomic_store(&g_block_mode, BLOCK_NONE);
    atomic_store(&g_sweep_pending, 0);

    pthread_mutex_lock(&g_uid_lock);
    g_allowed_count = 0;
    pthread_mutex_unlock(&g_uid_lock);

    pthread_mutex_lock(&g_stats_lock);
    g_slot_count = 0;
    pthread_mutex_unlock(&g_stats_lock);
}

// Sets the block mode (0 none, 1 soft, 2 hard). Takes effect for new flows at once and
// for the open ones within about a second. Safe to call from any thread.
JNIEXPORT void JNICALL
Java_com_snefee_tally_vpn_VpnEngine_nativeSetBlockMode(JNIEnv *env, jobject thiz, jint mode) {
    if (mode < BLOCK_NONE || mode > BLOCK_HARD)
        mode = BLOCK_NONE;

    atomic_store(&g_block_mode, (int) mode);
    atomic_store(&g_sweep_pending, 1);
}

// Replaces the list of app uids that the soft limiter lets through.
JNIEXPORT void JNICALL
Java_com_snefee_tally_vpn_VpnEngine_nativeSetAllowedUids(JNIEnv *env, jobject thiz, jintArray uids) {
    jint tmp[MAX_ALLOWED_UIDS];
    jsize n = (uids != NULL) ? (*env)->GetArrayLength(env, uids) : 0;

    if (n > MAX_ALLOWED_UIDS)
        n = MAX_ALLOWED_UIDS;

    if (n > 0)
        (*env)->GetIntArrayRegion(env, uids, 0, n, tmp);

    pthread_mutex_lock(&g_uid_lock);
    for (jsize i = 0; i < n; i++)
        g_allowed_uids[i] = (int) tmp[i];
    g_allowed_count = (int) n;
    pthread_mutex_unlock(&g_uid_lock);

    atomic_store(&g_sweep_pending, 1);
}

// Returns the per-app bytes counted since the previous call as a flat list of
// { uid, uploadBytes, downloadBytes } triples (uid -1 = owner unknown), and starts over.
JNIEXPORT jlongArray JNICALL
Java_com_snefee_tally_vpn_VpnEngine_nativeDrainUidCounters(JNIEnv *env, jobject thiz) {
    jlong values[MAX_UID_SLOTS * 3];
    int n;

    pthread_mutex_lock(&g_stats_lock);
    n = g_slot_count;
    for (int i = 0; i < n; i++) {
        values[i * 3] = (jlong) g_slots[i].uid;
        values[i * 3 + 1] = (jlong) g_slots[i].tx;
        values[i * 3 + 2] = (jlong) g_slots[i].rx;
    }
    g_slot_count = 0;
    pthread_mutex_unlock(&g_stats_lock);

    jlongArray arr = (*env)->NewLongArray(env, n * 3);
    if (arr == NULL)
        return NULL;

    if (n > 0)
        (*env)->SetLongArrayRegion(env, arr, 0, n * 3, values);
    return arr;
}

// Returns { uploadBytes, downloadBytes, activeConnections } since nativeReset().
JNIEXPORT jlongArray JNICALL
Java_com_snefee_tally_vpn_VpnEngine_nativeReadCounters(JNIEnv *env, jobject thiz) {
    jlong values[3];

    values[0] = (jlong) atomic_load(&g_tx_bytes);
    values[1] = (jlong) atomic_load(&g_rx_bytes);
    values[2] = (jlong) atomic_load(&g_conns);

    jlongArray arr = (*env)->NewLongArray(env, 3);
    if (arr == NULL)
        return NULL;

    (*env)->SetLongArrayRegion(env, arr, 0, 3, values);
    return arr;
}
