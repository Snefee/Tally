package com.snefee.tally.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import com.snefee.tally.MainActivity
import com.snefee.tally.R
import com.snefee.tally.data.BlockMode
import com.snefee.tally.data.BlockState
import com.snefee.tally.data.EngineState
import com.snefee.tally.data.EngineStatus
import com.snefee.tally.data.Settings
import com.snefee.tally.data.SettingsStore
import com.snefee.tally.data.UsageStore
import com.snefee.tally.net.InterfaceStats
import com.snefee.tally.net.WifiMonitor
import com.snefee.tally.util.Format
import com.snefee.tally.data.IpMode
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

// Local VPN that never leaves the phone: every packet is read from the TUN, forwarded
// to the real network by the native engine and counted on the way. Nothing is sent to
// any VPN server, the VPN only exists to be able to see (and to cut) the traffic.
class TallyVpnService : VpnService() {

    private val engine = VpnEngine()
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var usage: UsageStore
    private lateinit var settingsStore: SettingsStore
    private lateinit var wifi: WifiMonitor
    private lateinit var connectivity: ConnectivityManager

    private var tunInterface: ParcelFileDescriptor? = null
    private var worker: Thread? = null
    private var ticker: ScheduledExecutorService? = null

    @Volatile
    private var running = false

    // Incremented on every start, only touched on the main thread.
    private var sessionId = 0

    // Everything below is only touched by the ticker thread (reset requests are
    // queued onto it), except for the resets in startEngine() before it exists.
    private var lastUpload = 0L
    private var lastDownload = 0L
    private var referenceBase: InterfaceStats.Counters? = null
    private var referenceInterface: String? = null
    private var sessionUpload = 0L
    private var sessionDownload = 0L
    private var lastNotificationText = ""

    // What the native engine was last told, so that it is only told again on a change.
    private var blockState = BlockState.NONE
    private var pushedPackages: Set<String>? = null

    override fun onCreate() {
        super.onCreate()
        usage = UsageStore.get(this)
        settingsStore = SettingsStore.get(this)
        wifi = WifiMonitor(this)
        connectivity = getSystemService(ConnectivityManager::class.java)
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                // The user asked for it, so no reminder.
                VpnReminder.setWanted(this, false)
                stopEngine()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESET -> resetCounter()
            // ACTION_START, or null when the system restarts the service / always-on VPN.
            else -> startEngine()
        }
        return START_STICKY
    }

    override fun onRevoke() {
        // The user switched the VPN off in system settings, or another VPN took over.
        remindIfWanted()
        stopEngine()
        super.onRevoke()
    }

    override fun onDestroy() {
        // Only matters when the system ended the service. After a stop by the user the flag is off.
        remindIfWanted()
        stopEngine()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- start / stop

    private fun startEngine() {
        // Must happen right away, also when already running: every startForegroundService()
        // call has to be answered with startForeground() within seconds.
        enterForeground(lastNotificationText.ifEmpty { getString(R.string.notification_starting) })

        if (running) return

        val families = chooseFamilies(settingsStore.settings.value.ipMode)

        val tun = try {
            buildTunnel(families).establish()
        } catch (e: Exception) {
            Log.e(TAG, "Cannot establish the VPN", e)
            null
        }

        if (tun == null) {
            // Consent missing or revoked.
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        tunInterface = tun
        running = true
        VpnReminder.setWanted(this, true)
        VpnReminder.cancel(this)
        val thisSession = ++sessionId

        lastUpload = 0L
        lastDownload = 0L
        referenceBase = null
        referenceInterface = null
        sessionUpload = 0L
        sessionDownload = 0L
        lastNotificationText = ""

        // nativeReset() also clears the block mode, so the engine starts unblocked.
        blockState = BlockState.NONE
        pushedPackages = null

        engine.nativeReset()
        wifi.start()
        EngineState.update { it.copy(running = true, ipv4 = families.v4, ipv6 = families.v6) }

        worker = Thread({
            val result = engine.nativeRun(this, tun.fd, MTU)
            Log.i(TAG, "Engine exited with code $result")

            mainHandler.post {
                // Still marked as running means nobody asked for the stop, e.g. the TUN died.
                // The session check keeps a late callback from killing a newer session.
                if (running && sessionId == thisSession) {
                    remindIfWanted()
                    stopEngine()
                    stopSelf()
                }
            }
        }, "tally-engine").also { it.start() }

        ticker = Executors.newSingleThreadScheduledExecutor().also {
            it.scheduleWithFixedDelay(::tick, 1, 1, TimeUnit.SECONDS)
        }
    }

    private fun stopEngine() {
        if (!running) return
        running = false

        engine.nativeStop()

        ticker?.let {
            it.shutdown()
            it.awaitTermination(1, TimeUnit.SECONDS)
        }
        ticker = null

        worker?.let {
            try {
                it.join(WORKER_JOIN_TIMEOUT_MS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        worker = null

        // Closing the TUN is also the fallback that ends the loop if the stop signal was missed.
        try {
            tunInterface?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Closing the TUN failed", e)
        }
        tunInterface = null

        wifi.stop()
        usage.flush()
        EngineState.update { EngineStatus() }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    // The VPN is about to stop without the user asking for it: tell them, if they want that.
    private fun remindIfWanted() {
        if (running && VpnReminder.isWanted(this) && settingsStore.settings.value.remindVpnOff) {
            VpnReminder.post(this)
        }
    }

    private fun resetCounter() {
        val queue = ticker
        if (queue == null) {
            usage.reset()
        } else {
            // Run between two ticks so the reset cannot interleave with a count.
            queue.execute {
                usage.reset()
                referenceBase = null
                referenceInterface = null
                sessionUpload = 0L
                sessionDownload = 0L
            }
        }
    }

    // ---------------------------------------------------------------- counting

    private fun tick() {
        try {
            val settings = settingsStore.settings.value

            // The daily reset. Checked first, so that the traffic of this tick lands in the new day.
            usage.checkReset(settings)

            val counters = engine.nativeReadCounters() ?: return

            val deltaUpload = (counters[0] - lastUpload).coerceAtLeast(0L)
            val deltaDownload = (counters[1] - lastDownload).coerceAtLeast(0L)
            lastUpload = counters[0]
            lastDownload = counters[1]

            val wifiState = wifi.state.value

            // Only Wi-Fi counts. On mobile data the traffic still flows, it is just not counted.
            if (wifiState.up) usage.add(deltaUpload, deltaDownload)

            // Per-app split of the same traffic. Always drained, so that nothing piles up
            // while Wi-Fi is down.
            val perApp = engine.nativeDrainUidCounters()
            if (wifiState.up && perApp != null) usage.addApps(perApp)

            // Accuracy check: compare our count with the interface counter over the same window.
            val iface = wifiState.iface
            val reference = if (wifiState.up && iface != null) InterfaceStats.read(iface) else null
            var referenceUpload: Long? = null
            var referenceDownload: Long? = null

            if (reference != null) {
                val base = referenceBase

                // Counters going backwards means the interface was reset (e.g. a reboot).
                if (base == null ||
                    referenceInterface != iface ||
                    reference.txBytes < base.txBytes ||
                    reference.rxBytes < base.rxBytes
                ) {
                    // Start a new comparison window. This tick's traffic is not in it.
                    referenceBase = reference
                    referenceInterface = iface
                    sessionUpload = 0L
                    sessionDownload = 0L
                } else {
                    sessionUpload += deltaUpload
                    sessionDownload += deltaDownload
                    referenceUpload = reference.txBytes - base.txBytes
                    referenceDownload = reference.rxBytes - base.rxBytes
                }
            }

            applyPolicy(usage.usage.value.totalBytes, settings, wifiState.up)

            EngineState.update {
                it.copy(
                    running = true,
                    wifiUp = wifiState.up,
                    wifiInterface = iface,
                    sessionUploadBytes = sessionUpload,
                    sessionDownloadBytes = sessionDownload,
                    referenceUploadBytes = referenceUpload,
                    referenceDownloadBytes = referenceDownload,
                    activeConnections = counters[2],
                    blockState = blockState,
                )
            }

            updateNotification(wifiState.up, settings)
        } catch (e: Exception) {
            // A failing tick must not cancel the schedule.
            Log.e(TAG, "Tick failed", e)
        }
    }

    // ---------------------------------------------------------------- limits and blocking

    // Compares the usage with the limits: tells the engine what to block, and shows the alerts.
    private fun applyPolicy(total: Long, settings: Settings, wifiUp: Boolean) {
        // The allow-list goes first, so that the soft limiter never works with a stale one.
        if (settings.allowedPackages != pushedPackages) {
            engine.nativeSetAllowedUids(resolveAllowedUids(settings.allowedPackages))
            pushedPackages = settings.allowedPackages
        }

        val byUsage = when (settings.blockMode) {
            BlockMode.OFF -> BlockState.NONE
            BlockMode.SOFT -> if (total >= settings.softLimitBytes) BlockState.SOFT else BlockState.NONE
            BlockMode.HARD -> if (total >= settings.limitBytes) BlockState.HARD else BlockState.NONE
        }

        // Blocking is about the Wi-Fi allowance, never cut mobile data because of it.
        val wanted = if (wifiUp) byUsage else BlockState.NONE

        if (wanted != blockState) {
            engine.nativeSetBlockMode(wanted.nativeValue)
            blockState = wanted
        }

        announceBlock(byUsage)
        announceWarnings(total, settings)
    }

    // Warnings at the chosen percents, plus one when the limit itself is reached. Each is shown
    // once per day. If several were crossed at once (e.g. after changing the settings) only
    // the highest one is shown.
    private fun announceWarnings(total: Long, settings: Settings) {
        val limit = settings.limitBytes
        if (limit <= 0L) return

        val percent = total * 100.0 / limit
        val done = usage.notified().toMutableSet()
        var changed = false
        var highest = 0

        for (p in settings.warnPercents + LIMIT_PERCENT) {
            if (percent >= p) {
                if (done.add(p)) {
                    changed = true
                    if (p > highest) highest = p
                }
            } else if (done.remove(p)) {
                // Usage fell below it again (a higher limit), it may warn again later.
                changed = true
            }
        }

        if (changed) usage.setNotified(done)
        if (highest == 0) return

        val used = Format.bytes(total, settings.binaryUnits)
        val max = Format.bytes(limit, settings.binaryUnits)

        if (highest >= LIMIT_PERCENT) {
            postAlert(
                ALERT_WARNING_ID,
                getString(R.string.alert_limit_title),
                getString(R.string.alert_limit_text, used, max),
            )
        } else {
            postAlert(
                ALERT_WARNING_ID,
                getString(R.string.alert_warning_title),
                getString(R.string.alert_warning_text, highest, used, max),
            )
        }
    }

    // Tells the user when a block starts. [byUsage] is the state the usage asks for,
    // regardless of Wi-Fi, so a flapping Wi-Fi connection does not repeat the alert.
    private fun announceBlock(byUsage: BlockState) {
        val done = usage.notified().toMutableSet()
        var changed = false

        if (byUsage == BlockState.NONE) {
            changed = done.remove(EVENT_SOFT) or done.remove(EVENT_HARD)
        } else if (blockState != BlockState.NONE) {
            val event = if (blockState == BlockState.HARD) EVENT_HARD else EVENT_SOFT
            if (done.add(event)) {
                changed = true
                if (blockState == BlockState.HARD) {
                    postAlert(
                        ALERT_BLOCK_ID,
                        getString(R.string.alert_hard_title),
                        getString(R.string.alert_hard_text),
                    )
                } else {
                    postAlert(
                        ALERT_BLOCK_ID,
                        getString(R.string.alert_soft_title),
                        getString(R.string.alert_soft_text),
                    )
                }
            }
        }

        if (changed) usage.setNotified(done)
    }

    @Suppress("DEPRECATION")
    private fun resolveAllowedUids(packages: Set<String>): IntArray =
        packages.mapNotNull { pkg ->
            try {
                packageManager.getApplicationInfo(pkg, 0).uid
            } catch (e: PackageManager.NameNotFoundException) {
                null // uninstalled, or not visible to us
            }
        }.toIntArray()

    // Called by the native engine, on its own thread, for every new connection (see vpncore.c).
    // Returns the uid of the app that owns the connection, or -1 when it cannot be found.
    // The addresses are IPv4 addresses packed as a.b.c.d = a<<24 | b<<16 | c<<8 | d.
    fun resolveUid(protocol: Int, srcAddr: Int, srcPort: Int, dstAddr: Int, dstPort: Int): Int {
        return try {
            connectivity.getConnectionOwnerUid(
                protocol,
                InetSocketAddress(ipv4(srcAddr), srcPort),
                InetSocketAddress(ipv4(dstAddr), dstPort),
            )
        } catch (e: Exception) {
            Process.INVALID_UID
        }
    }

    // Same as resolveUid() for IPv6 flows, the addresses are 16 raw bytes each.
    fun resolveUid6(protocol: Int, srcAddr: ByteArray, srcPort: Int, dstAddr: ByteArray, dstPort: Int): Int {
        return try {
            connectivity.getConnectionOwnerUid(
                protocol,
                InetSocketAddress(InetAddress.getByAddress(srcAddr), srcPort),
                InetSocketAddress(InetAddress.getByAddress(dstAddr), dstPort),
            )
        } catch (e: Exception) {
            Process.INVALID_UID
        }
    }

    private fun ipv4(packed: Int): InetAddress = InetAddress.getByAddress(
        byteArrayOf(
            (packed ushr 24).toByte(),
            (packed ushr 16).toByte(),
            (packed ushr 8).toByte(),
            packed.toByte(),
        ),
    )

    // ---------------------------------------------------------------- tunnel setup

    // The IP versions the tunnel carries. A version that is not routed into the tunnel is
    // blocked for the apps (Android has no route for it), which is what "IPv4 only" means.
    private data class Families(val v4: Boolean, val v6: Boolean)

    private fun chooseFamilies(mode: IpMode): Families = when (mode) {
        IpMode.IPV4 -> Families(v4 = true, v6 = false)
        IpMode.IPV6 -> Families(v4 = false, v6 = true)
        IpMode.BOTH -> Families(v4 = true, v6 = true)
        IpMode.AUTO -> detectFamilies()
    }

    // Auto: IPv6 is carried only when the real network can use it (a global address and an
    // IPv6 default route). Otherwise the apps would try IPv6 first and wait for it to fail.
    // IPv4 stays on in any case, an IPv6-only network still reaches IPv4 hosts through NAT64.
    private fun detectFamilies(): Families {
        val props = underlyingLinkProperties() ?: return Families(v4 = true, v6 = false)

        val hasGlobalV6 = props.linkAddresses.any {
            val address = it.address
            address is Inet6Address && !address.isLinkLocalAddress && !address.isLoopbackAddress
        }
        val hasV6Route = props.routes.any { it.isDefaultRoute && it.destination.address is Inet6Address }

        return Families(v4 = true, v6 = hasGlobalV6 && hasV6Route)
    }

    private fun buildTunnel(families: Families): Builder {
        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(MTU)
            // Blocking mode: writes wait for room in the TUN instead of failing with EAGAIN.
            .setBlocking(true)
            .setConfigureIntent(openAppIntent())

        if (families.v4) {
            builder.addAddress(TUN_ADDRESS, 30)
            builder.addRoute("0.0.0.0", 0)
        }
        if (families.v6) {
            builder.addAddress(TUN_ADDRESS6, 126)
            builder.addRoute("::", 0)
        }

        for (dns in findDnsServers(families)) builder.addDnsServer(dns)

        try {
            // This app has nothing to count. Keeping it out also rules out a traffic loop.
            builder.addDisallowedApplication(packageName)
        } catch (e: PackageManager.NameNotFoundException) {
            Log.w(TAG, "Cannot exclude own package", e)
        }

        return builder
    }

    // The apps resolve names through the TUN, so the VPN has to name a DNS server. Use the
    // ones of the real network: the packets to them are forwarded like any other traffic.
    // Only servers of a carried IP version are useful, the others could not be reached through
    // the tunnel. Link-local IPv6 servers are skipped too: they need a scope the tunnel cannot give.
    private fun findDnsServers(families: Families): List<String> {
        val servers = underlyingLinkProperties()
            ?.dnsServers
            .orEmpty()
            .filter { dns ->
                when (dns) {
                    is Inet4Address -> families.v4
                    is Inet6Address -> families.v6 && !dns.isLinkLocalAddress
                    else -> false
                }
            }
            .mapNotNull { it.hostAddress }

        return servers.ifEmpty { listOf(if (families.v4) FALLBACK_DNS else FALLBACK_DNS6) }
    }

    @Suppress("DEPRECATION")
    private fun underlyingLinkProperties(): LinkProperties? {
        val candidates = connectivity.allNetworks.filter { network ->
            val caps = connectivity.getNetworkCapabilities(network)
            caps != null &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        }

        val chosen = candidates.firstOrNull {
            connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } ?: candidates.firstOrNull() ?: return null

        return connectivity.getLinkProperties(chosen)
    }

    // ---------------------------------------------------------------- notifications

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java)

        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW,
            ).apply { setShowBadge(false) },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                ALERT_CHANNEL_ID, getString(R.string.channel_alerts_name), NotificationManager.IMPORTANCE_HIGH,
            ),
        )
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun enterForeground(text: String) {
        val notification = buildNotification(text)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(counting: Boolean, settings: Settings) {
        val total = usage.usage.value.totalBytes
        val binary = settings.binaryUnits

        val base = when {
            !counting -> getString(R.string.notification_no_wifi, Format.bytes(total, binary))
            !settings.showCounterInNotification -> getString(R.string.notification_counting_hidden)
            else -> {
                val limit = settings.limitBytes
                val percent = if (limit > 0L) (total * 100L / limit).coerceAtMost(999L).toInt() else 0
                val left = (limit - total).coerceAtLeast(0L)
                getString(
                    R.string.notification_counting,
                    Format.bytes(total, binary),
                    Format.bytes(limit, binary),
                    percent,
                    Format.bytes(left, binary),
                )
            }
        }

        val suffix = when (blockState) {
            BlockState.NONE -> ""
            BlockState.SOFT -> " · " + getString(R.string.notification_suffix_soft)
            BlockState.HARD -> " · " + getString(R.string.notification_suffix_hard)
        }

        val text = base + suffix

        // Only post when the text changed, notification updates are rate limited by the system.
        if (text == lastNotificationText) return
        lastNotificationText = text

        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, TallyVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_stat_tally),
            getString(R.string.action_stop),
            stopIntent,
        ).build()

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_tally)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(stopAction)
            .build()
    }

    private fun postAlert(id: Int, title: String, text: String) {
        val notification = Notification.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_tally)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()

        getSystemService(NotificationManager::class.java).notify(id, notification)
    }

    companion object {
        const val ACTION_START = "com.snefee.tally.action.START"
        const val ACTION_STOP = "com.snefee.tally.action.STOP"
        const val ACTION_RESET = "com.snefee.tally.action.RESET"

        private const val TAG = "TallyVpn"
        private const val CHANNEL_ID = "counter"
        private const val ALERT_CHANNEL_ID = "alerts"
        private const val NOTIFICATION_ID = 1
        private const val ALERT_WARNING_ID = 2
        private const val ALERT_BLOCK_ID = 3
        private const val LIMIT_PERCENT = 100

        // Ids in the "already announced" set that cannot clash with warning percents (1..100).
        private const val EVENT_SOFT = 1001
        private const val EVENT_HARD = 1002

        private const val MTU = 1500
        private const val TUN_ADDRESS = "10.215.173.1"
        private const val TUN_ADDRESS6 = "fd00:215:173::1"
        private const val FALLBACK_DNS = "1.1.1.1"
        private const val FALLBACK_DNS6 = "2606:4700:4700::1111"
        private const val WORKER_JOIN_TIMEOUT_MS = 1500L

        fun start(context: Context) {
            context.startForegroundService(
                Intent(context, TallyVpnService::class.java).setAction(ACTION_START),
            )
        }

        fun stop(context: Context) {
            context.startService(Intent(context, TallyVpnService::class.java).setAction(ACTION_STOP))
        }

        fun resetCounter(context: Context) {
            context.startService(Intent(context, TallyVpnService::class.java).setAction(ACTION_RESET))
        }
    }
}
