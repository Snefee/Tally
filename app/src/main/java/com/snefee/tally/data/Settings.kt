package com.snefee.tally.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// What happens when the daily limit is used up.
enum class BlockMode { OFF, SOFT, HARD }

// What is being blocked right now. nativeValue is what vpncore.c expects.
enum class BlockState(val nativeValue: Int) {
    NONE(0),
    SOFT(1),
    HARD(2),
}

// Which IP versions the tunnel carries. AUTO picks per network when the VPN starts.
enum class IpMode { IPV4, IPV6, BOTH, AUTO }
enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Settings(
    val limitGb: Double = 4.0,
    // false: 1 GB = 1000^3 bytes (how most providers count), true: 1 GiB = 1024^3 bytes.
    val binaryUnits: Boolean = false,
    // Percent of the limit at which a warning is shown. The limit itself (100) always warns.
    val warnPercents: List<Int> = listOf(50, 75, 90),
    val resetHour: Int = 0,
    val resetMinute: Int = 0,
    // null = use the time zone of the phone, otherwise a fixed offset from UTC in minutes.
    val resetUtcOffsetMinutes: Int? = null,
    val blockMode: BlockMode = BlockMode.OFF,
    // Where the soft limiter starts (only used in BlockMode.SOFT).
    val softLimitGb: Double = 3.85,
    // true: the limiter starts at softLimitPercent of the daily limit instead of at softLimitGb.
    val softLimitInPercent: Boolean = false,
    val softLimitPercent: Double = 95.0,
    // Packages that keep internet while the soft limiter is on.
    val allowedPackages: Set<String> = emptySet(),
    val showCounterInNotification: Boolean = true,
    // Read when the VPN starts, a change applies the next time it is started.
    val ipMode: IpMode = IpMode.AUTO,
    // A notification when the VPN is off although it was started and not stopped by the user.
    val remindVpnOff: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
) {
    private val bytesPerGb: Double get() = if (binaryUnits) 1024.0 * 1024.0 * 1024.0 else 1_000_000_000.0

    val limitBytes: Long get() = (limitGb * bytesPerGb).toLong()
    val softLimitBytes: Long
        get() = if (softLimitInPercent) {
            (limitBytes * softLimitPercent / 100.0).toLong()
        } else {
            (softLimitGb * bytesPerGb).toLong()
        }

    val unitLabel: String get() = if (binaryUnits) "GiB" else "GB"

    // Keeps whatever the UI or the stored values deliver inside sane bounds.
    fun sanitized(): Settings = copy(
        limitGb = limitGb.coerceIn(0.01, 100_000.0),
        softLimitGb = softLimitGb.coerceIn(0.0, 100_000.0),
        softLimitPercent = softLimitPercent.coerceIn(0.0, 100.0),
        warnPercents = warnPercents.filter { it in 1..99 }.distinct().sorted(),
        resetHour = resetHour.coerceIn(0, 23),
        resetMinute = resetMinute.coerceIn(0, 59),
        resetUtcOffsetMinutes = resetUtcOffsetMinutes?.coerceIn(-18 * 60, 18 * 60),
    )
}

// Process-wide settings, persisted in SharedPreferences.
class SettingsStore private constructor(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private fun load(): Settings {
        val d = Settings()

        val warn = prefs.getString(KEY_WARN, null)
            ?.split(",")
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?: d.warnPercents

        val storedMode = prefs.getString(KEY_BLOCK_MODE, null)
        val mode = if (storedMode == "MEDIUM") BlockMode.SOFT else BlockMode.values().firstOrNull { it.name == storedMode }
            ?: d.blockMode

        val softLimit = (prefs.getString(KEY_SOFT_LIMIT, null) ?: prefs.getString(KEY_MEDIUM_LIMIT, null))
            ?.toDoubleOrNull() ?: d.softLimitGb

        return Settings(
            limitGb = prefs.getString(KEY_LIMIT, null)?.toDoubleOrNull() ?: d.limitGb,
            binaryUnits = prefs.getBoolean(KEY_BINARY, d.binaryUnits),
            warnPercents = warn,
            resetHour = prefs.getInt(KEY_RESET_HOUR, d.resetHour),
            resetMinute = prefs.getInt(KEY_RESET_MINUTE, d.resetMinute),
            resetUtcOffsetMinutes = if (prefs.contains(KEY_RESET_UTC)) prefs.getInt(KEY_RESET_UTC, 0) else null,
            blockMode = mode,
            softLimitGb = softLimit,
            softLimitInPercent = prefs.getBoolean(KEY_SOFT_IN_PERCENT, d.softLimitInPercent),
            softLimitPercent = prefs.getString(KEY_SOFT_PERCENT, null)?.toDoubleOrNull() ?: d.softLimitPercent,
            allowedPackages = prefs.getStringSet(KEY_ALLOWED, null)?.toSet() ?: d.allowedPackages,
            showCounterInNotification = prefs.getBoolean(KEY_SHOW_COUNTER, d.showCounterInNotification),
            ipMode = IpMode.values().firstOrNull { it.name == prefs.getString(KEY_IP_MODE, null) } ?: d.ipMode,
            remindVpnOff = prefs.getBoolean(KEY_REMIND_VPN_OFF, d.remindVpnOff),
            themeMode = ThemeMode.values().firstOrNull { it.name == prefs.getString(KEY_THEME_MODE, null) } ?: d.themeMode,
        ).sanitized()
    }

    private fun save(s: Settings) {
        prefs.edit().apply {
            putString(KEY_LIMIT, s.limitGb.toString())
            putBoolean(KEY_BINARY, s.binaryUnits)
            putString(KEY_WARN, s.warnPercents.joinToString(","))
            putInt(KEY_RESET_HOUR, s.resetHour)
            putInt(KEY_RESET_MINUTE, s.resetMinute)
            val offset = s.resetUtcOffsetMinutes
            if (offset == null) remove(KEY_RESET_UTC) else putInt(KEY_RESET_UTC, offset)
            putString(KEY_BLOCK_MODE, s.blockMode.name)
            putString(KEY_SOFT_LIMIT, s.softLimitGb.toString())
            putBoolean(KEY_SOFT_IN_PERCENT, s.softLimitInPercent)
            putString(KEY_SOFT_PERCENT, s.softLimitPercent.toString())
            putStringSet(KEY_ALLOWED, HashSet(s.allowedPackages))
            putBoolean(KEY_SHOW_COUNTER, s.showCounterInNotification)
            putString(KEY_IP_MODE, s.ipMode.name)
            putBoolean(KEY_REMIND_VPN_OFF, s.remindVpnOff)
            putString(KEY_THEME_MODE, s.themeMode.name)
        }.apply()
    }

    @Synchronized
    fun update(transform: (Settings) -> Settings) {
        val old = _settings.value
        val new = transform(old).sanitized()
        if (new == old) return

        save(new)
        _settings.value = new

        val scheduleChanged = old.resetHour != new.resetHour ||
            old.resetMinute != new.resetMinute ||
            old.resetUtcOffsetMinutes != new.resetUtcOffsetMinutes

        // A new schedule must not trigger a reset for a boundary that is already in the past.
        if (scheduleChanged) {
            UsageStore.get(context).setAnchor(ResetSchedule.lastBoundary(System.currentTimeMillis(), new))
        }
    }

    companion object {
        private const val PREFS_NAME = "settings"
        private const val KEY_LIMIT = "limit_gb"
        private const val KEY_BINARY = "binary_units"
        private const val KEY_WARN = "warn_percents"
        private const val KEY_RESET_HOUR = "reset_hour"
        private const val KEY_RESET_MINUTE = "reset_minute"
        private const val KEY_RESET_UTC = "reset_utc_offset_minutes"
        private const val KEY_BLOCK_MODE = "block_mode"
        private const val KEY_SOFT_LIMIT = "soft_limit_gb"
        private const val KEY_SOFT_IN_PERCENT = "soft_limit_in_percent"
        private const val KEY_SOFT_PERCENT = "soft_limit_percent"
        private const val KEY_MEDIUM_LIMIT = "medium_limit_gb"
        private const val KEY_ALLOWED = "allowed_packages"
        private const val KEY_SHOW_COUNTER = "show_counter"
        private const val KEY_IP_MODE = "ip_mode"
        private const val KEY_REMIND_VPN_OFF = "remind_vpn_off"
        private const val KEY_THEME_MODE = "theme_mode"

        @Volatile
        private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore =
            instance ?: synchronized(this) {
                instance ?: SettingsStore(context.applicationContext).also { instance = it }
            }
    }
}

