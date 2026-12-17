package com.snefee.tally.data

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.ZoneId

// Bytes counted on Wi-Fi since [sinceMillis] (the last reset).
data class Usage(
    val uploadBytes: Long = 0L,
    val downloadBytes: Long = 0L,
    val sinceMillis: Long = System.currentTimeMillis(),
) {
    val totalBytes: Long get() = uploadBytes + downloadBytes
}

// Bytes of one app (one uid) since the last reset.
data class AppBytes(val upload: Long = 0L, val download: Long = 0L) {
    val total: Long get() = upload + download
}

// Wi-Fi bytes of one finished counting period (a day, normally), started at [startMillis].
data class DayRecord(val startMillis: Long, val bytes: Long)

// Process-wide usage counter, persisted so a restart of the app or the service
// does not lose the count. Writes are throttled, flush() forces one.
class UsageStore private constructor(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var lastPersist = 0L

    private val _usage = MutableStateFlow(load())
    val usage: StateFlow<Usage> = _usage.asStateFlow()

    // Per-app bytes of the current period, keyed by uid. -1 collects traffic whose owner is unknown.
    private val _apps = MutableStateFlow(parseApps(prefs.getString(KEY_APPS, "")))
    val apps: StateFlow<Map<Int, AppBytes>> = _apps.asStateFlow()

    // Finished periods, oldest first, at most [MAX_HISTORY] of them.
    private val _history = MutableStateFlow(parseHistory(prefs.getString(KEY_HISTORY, "")))
    val history: StateFlow<List<DayRecord>> = _history.asStateFlow()

    private fun load(): Usage {
        var since = prefs.getLong(KEY_SINCE, 0L)
        if (since == 0L) {
            since = System.currentTimeMillis()
            prefs.edit().putLong(KEY_SINCE, since).apply()
        }
        return Usage(
            uploadBytes = prefs.getLong(KEY_UPLOAD, 0L),
            downloadBytes = prefs.getLong(KEY_DOWNLOAD, 0L),
            sinceMillis = since,
        )
    }

    @Synchronized
    fun add(upload: Long, download: Long) {
        if (upload <= 0L && download <= 0L) return

        val current = _usage.value
        _usage.value = current.copy(
            uploadBytes = current.uploadBytes + upload.coerceAtLeast(0L),
            downloadBytes = current.downloadBytes + download.coerceAtLeast(0L),
        )

        val now = SystemClock.elapsedRealtime()
        if (now - lastPersist >= PERSIST_INTERVAL_MS) persist(now)
    }

    // [values] is a flat list of { uid, upload, download } triples from the native engine.
    @Synchronized
    fun addApps(values: LongArray) {
        if (values.size < 3) return

        val map = _apps.value.toMutableMap()
        var i = 0
        while (i + 2 < values.size) {
            val uid = values[i].toInt()
            val current = map[uid] ?: AppBytes()
            map[uid] = AppBytes(
                upload = current.upload + values[i + 1].coerceAtLeast(0L),
                download = current.download + values[i + 2].coerceAtLeast(0L),
            )
            i += 3
        }
        _apps.value = map

        val now = SystemClock.elapsedRealtime()
        if (now - lastPersist >= PERSIST_INTERVAL_MS) persist(now)
    }

    @Synchronized
    fun flush() {
        persist(SystemClock.elapsedRealtime())
    }

    // Zeroes the counter, and forgets which warnings were already shown for it.
    @Synchronized
    fun reset() {
        // Keep the finished period for the weekly chart.
        val finished = _usage.value
        if (finished.totalBytes > 0L) {
            _history.value = (_history.value + DayRecord(finished.sinceMillis, finished.totalBytes))
                .takeLast(MAX_HISTORY)
        }

        _usage.value = Usage()
        _apps.value = emptyMap()
        prefs.edit().remove(KEY_NOTIFIED).apply()
        persist(SystemClock.elapsedRealtime())
    }

    // ---------------------------------------------------------------- daily reset

    // Declares [boundary] (a reset moment) as handled, without resetting anything.
    @Synchronized
    fun setAnchor(boundary: Long) {
        prefs.edit()
            .putLong(KEY_ANCHOR, boundary)
            .putString(KEY_ZONE, ZoneId.systemDefault().id)
            .apply()
    }

    // Resets the counter when a daily reset moment has passed since the last check.
    // Returns true when it did. Cheap, call it as often as needed.
    @Synchronized
    fun checkReset(settings: Settings, now: Long = System.currentTimeMillis()): Boolean {
        val boundary = ResetSchedule.lastBoundary(now, settings)
        val anchor = prefs.getLong(KEY_ANCHOR, 0L)
        val zoneChanged = settings.resetUtcOffsetMinutes == null &&
                prefs.getString(KEY_ZONE, null) != ZoneId.systemDefault().id

        // First run, or the phone changed its time zone (the ship sailed on). The wall clock
        // jumped, but no day has passed, so only re-anchor instead of resetting.
        if (anchor == 0L || zoneChanged) {
            setAnchor(boundary)
            return false
        }

        if (boundary > anchor) {
            setAnchor(boundary)
            reset()
            return true
        }

        // The clock went backwards, keep the current day going.
        if (boundary < anchor) setAnchor(boundary)
        return false
    }

    // ---------------------------------------------------------------- shown alerts

    // Alert events (warning percents and block events) that were already announced since the
    // last reset, so that each one is announced once.
    @Synchronized
    fun notified(): Set<Int> =
        prefs.getString(KEY_NOTIFIED, "").orEmpty().split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()

    @Synchronized
    fun setNotified(events: Set<Int>) {
        prefs.edit().putString(KEY_NOTIFIED, events.sorted().joinToString(",")).apply()
    }

    private fun persist(now: Long) {
        val current = _usage.value
        prefs.edit()
            .putLong(KEY_UPLOAD, current.uploadBytes)
            .putLong(KEY_DOWNLOAD, current.downloadBytes)
            .putLong(KEY_SINCE, current.sinceMillis)
            .putString(KEY_APPS, _apps.value.entries.joinToString(",") { "${it.key}:${it.value.upload}:${it.value.download}" })
            .putString(KEY_HISTORY, _history.value.joinToString(",") { "${it.startMillis}:${it.bytes}" })
            .apply()
        lastPersist = now
    }

    private fun parseApps(text: String?): Map<Int, AppBytes> {
        val map = HashMap<Int, AppBytes>()
        for (item in text.orEmpty().split(",")) {
            val parts = item.split(":")
            if (parts.size != 3) continue
            val uid = parts[0].toIntOrNull() ?: continue
            val up = parts[1].toLongOrNull() ?: continue
            val down = parts[2].toLongOrNull() ?: continue
            map[uid] = AppBytes(up, down)
        }
        return map
    }

    private fun parseHistory(text: String?): List<DayRecord> =
        text.orEmpty().split(",").mapNotNull { item ->
            val parts = item.split(":")
            if (parts.size != 2) return@mapNotNull null
            val start = parts[0].toLongOrNull() ?: return@mapNotNull null
            val bytes = parts[1].toLongOrNull() ?: return@mapNotNull null
            DayRecord(start, bytes)
        }

    companion object {
        private const val PREFS_NAME = "usage"
        private const val KEY_UPLOAD = "upload_bytes"
        private const val KEY_DOWNLOAD = "download_bytes"
        private const val KEY_SINCE = "since_millis"
        private const val KEY_ANCHOR = "reset_anchor_millis"
        private const val KEY_ZONE = "reset_zone_id"
        private const val KEY_NOTIFIED = "notified_events"
        private const val KEY_APPS = "app_bytes"
        private const val KEY_HISTORY = "history"
        private const val MAX_HISTORY = 30
        private const val PERSIST_INTERVAL_MS = 3_000L

        @Volatile
        private var instance: UsageStore? = null

        fun get(context: Context): UsageStore =
            instance ?: synchronized(this) {
                instance ?: UsageStore(context.applicationContext).also { instance = it }
            }
    }
}