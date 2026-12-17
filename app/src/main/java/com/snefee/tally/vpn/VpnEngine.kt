package com.snefee.tally.vpn

import android.net.VpnService

// Thin JNI wrapper around the native zdtun based packet forwarder (see cpp/vpncore.c).
// The native functions are looked up by name, so the class and method names must
// stay in sync with the Java_com_snefee_tally_vpn_VpnEngine_* symbols in vpncore.c.
class VpnEngine {

    // Runs the packet loop on the calling thread. Blocks until nativeStop() is called
    // or the TUN fd dies. Returns 0 after a clean stop, a negative value on a setup error.
    // The service must have a public resolveUid(IIIII)I method, the engine calls it.
    external fun nativeRun(service: VpnService, tunFd: Int, mtu: Int): Int

    // Asks the packet loop to exit. Safe to call from any thread, at any time.
    external fun nativeStop()

    // Zeroes the counters, the block mode and the allow-list, and clears a pending
    // stop request. Call before nativeRun().
    external fun nativeReset()

    // Returns { uploadBytes, downloadBytes, activeConnections } since nativeReset().
    external fun nativeReadCounters(): LongArray?

    // Per-app bytes since the previous call, as flat { uid, upload, download } triples.
    // Uid -1 holds traffic whose owner could not be determined.
    external fun nativeDrainUidCounters(): LongArray?

    // 0 = no blocking, 1 = soft (only allowed apps and DNS), 2 = hard (everything).
    // Open connections that are no longer allowed are closed within about a second.
    external fun nativeSetBlockMode(mode: Int)

    // Uids of the apps that the soft limiter lets through.
    external fun nativeSetAllowedUids(uids: IntArray)

    companion object {
        init {
            System.loadLibrary("tally")
        }
    }
}
