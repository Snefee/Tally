package com.snefee.tally.ui

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.snefee.tally.R
import com.snefee.tally.data.BlockMode
import com.snefee.tally.data.IpMode
import com.snefee.tally.data.Settings
import com.snefee.tally.data.SettingsStore
import com.snefee.tally.data.ThemeMode
import com.snefee.tally.util.BatteryStatus
import com.snefee.tally.util.Format
import java.util.Locale

enum class SettingsCategory { LIMIT, RESET, BLOCK, NETWORK, NOTIFICATIONS, BACKGROUND, APPEARANCE, ABOUT }

private const val SOURCE_URL = "https://github.com/Snefee/Tally"
private const val PRIVACY_URL = "https://github.com/Snefee/Tally/blob/master/PRIVACY.md"

private fun titleOf(category: SettingsCategory): Int = when (category) {
    SettingsCategory.LIMIT -> R.string.settings_section_limit
    SettingsCategory.RESET -> R.string.settings_section_reset
    SettingsCategory.BLOCK -> R.string.settings_section_block
    SettingsCategory.NETWORK -> R.string.settings_section_network
    SettingsCategory.NOTIFICATIONS -> R.string.settings_section_notification
    SettingsCategory.BACKGROUND -> R.string.settings_section_background
    SettingsCategory.APPEARANCE -> R.string.settings_section_appearance
    SettingsCategory.ABOUT -> R.string.settings_section_about
}

private fun needsAttention(context: Context): Boolean =
    !BatteryStatus.isUnrestricted(context) || BatteryStatus.isPowerSaveOn(context)

// ---------------------------------------------------------------- the list of categories

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenCategory: (SettingsCategory) -> Unit) {
    val context = LocalContext.current
    val c = Tally.colors
    val settings by remember { SettingsStore.get(context).settings }.collectAsStateWithLifecycle()

    var attention by remember { mutableStateOf(needsAttention(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { attention = needsAttention(context) }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(horizontal = 20.dp),
        ) {
            ScreenHeader(
                title = stringResource(R.string.settings_title),
                backLabel = stringResource(R.string.button_back),
                onBack = onBack,
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 8.dp, bottom = 24.dp),
            ) {
                Panel(contentPadding = PaddingValues(0.dp)) {
                    SettingsCategory.values().forEachIndexed { index, category ->
                        if (index > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 22.dp), color = c.line)
                        HubRow(
                            title = stringResource(titleOf(category)),
                            summary = summaryOf(category, settings, attention),
                            onClick = { onOpenCategory(category) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HubRow(title: String, summary: String, onClick: () -> Unit) {
    val c = Tally.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        ChevronIcon(c.muted, 16.dp)
    }
}

// One line under each category that says how it is set right now.
@Composable
private fun summaryOf(category: SettingsCategory, s: Settings, attention: Boolean): String {
    val context = LocalContext.current

    return when (category) {
        SettingsCategory.LIMIT -> {
            val limit = Format.bytes(s.limitBytes, s.binaryUnits)
            if (s.warnPercents.isEmpty()) {
                stringResource(R.string.summary_limit_nowarn, limit)
            } else {
                stringResource(R.string.summary_limit_warn, limit, s.warnPercents.joinToString(", "))
            }
        }
        SettingsCategory.RESET -> {
            val time = String.format(Locale.US, "%02d:%02d", s.resetHour, s.resetMinute)
            val offset = s.resetUtcOffsetMinutes
            if (offset == null) {
                stringResource(R.string.summary_reset_phone, time)
            } else {
                stringResource(R.string.summary_reset_fixed, time, utcLabel(offset))
            }
        }
        SettingsCategory.BLOCK -> stringResource(
            when (s.blockMode) {
                BlockMode.OFF -> R.string.mode_off
                BlockMode.SOFT -> R.string.mode_soft
                BlockMode.HARD -> R.string.mode_hard
            },
        )
        SettingsCategory.NETWORK -> stringResource(
            when (s.ipMode) {
                IpMode.AUTO -> R.string.ip_auto
                IpMode.IPV4 -> R.string.ip_v4
                IpMode.IPV6 -> R.string.ip_v6
                IpMode.BOTH -> R.string.ip_both
            },
        )
        SettingsCategory.NOTIFICATIONS -> stringResource(
            R.string.summary_notifications,
            stringResource(if (s.showCounterInNotification) R.string.value_on else R.string.value_off),
            stringResource(if (s.remindVpnOff) R.string.value_on else R.string.value_off),
        )
        SettingsCategory.BACKGROUND ->
            stringResource(if (attention) R.string.summary_background_warn else R.string.summary_background_ok)
        SettingsCategory.APPEARANCE -> stringResource(themeName(s.themeMode))
        SettingsCategory.ABOUT -> stringResource(R.string.about_version, appVersion(context))
    }
}

private fun themeName(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
}

private fun utcLabel(minutes: Int): String {
    val sign = if (minutes < 0) "-" else "+"
    val abs = Math.abs(minutes)
    val hours = abs / 60
    val rest = abs % 60
    return if (rest == 0) "$sign$hours" else String.format(Locale.US, "%s%d:%02d", sign, hours, rest)
}

private fun appVersion(context: Context): String =
    try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

// ---------------------------------------------------------------- one category

@Composable
fun SettingsCategoryScreen(category: SettingsCategory, onBack: () -> Unit, onPickApps: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SettingsStore.get(context) }
    val settings by store.settings.collectAsStateWithLifecycle()

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(horizontal = 20.dp),
        ) {
            ScreenHeader(
                title = stringResource(titleOf(category)),
                backLabel = stringResource(R.string.button_back),
                onBack = onBack,
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (category) {
                    SettingsCategory.LIMIT -> LimitPage(settings, store)
                    SettingsCategory.RESET -> ResetPage(settings, store)
                    SettingsCategory.BLOCK -> BlockPage(settings, store, onPickApps)
                    SettingsCategory.NETWORK -> NetworkPage(settings, store)
                    SettingsCategory.NOTIFICATIONS -> NotificationPage(settings, store)
                    SettingsCategory.BACKGROUND -> BackgroundPage()
                    SettingsCategory.APPEARANCE -> AppearancePage(settings, store)
                    SettingsCategory.ABOUT -> AboutPage()
                }
            }
        }
    }
}

@Composable
private fun LimitPage(settings: Settings, store: SettingsStore) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            DecimalField(
                label = stringResource(R.string.settings_limit),
                value = settings.limitGb,
                suffix = settings.unitLabel,
                min = 0.01,
                onValid = { v -> store.update { it.copy(limitGb = v) } },
            )

            SwitchRow(
                title = stringResource(R.string.settings_binary),
                hint = stringResource(R.string.settings_binary_hint),
                checked = settings.binaryUnits,
                onChange = { v -> store.update { it.copy(binaryUnits = v) } },
            )

            PercentListField(
                label = stringResource(R.string.settings_warnings),
                hint = stringResource(R.string.settings_warnings_hint),
                values = settings.warnPercents,
                onValid = { list -> store.update { it.copy(warnPercents = list) } },
            )
        }
    }
}

@Composable
private fun ResetPage(settings: Settings, store: SettingsStore) {
    val context = LocalContext.current
    val offset = settings.resetUtcOffsetMinutes

    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.settings_reset_time), style = MaterialTheme.typography.bodyLarge)
                OutlinedButton(onClick = {
                    TimePickerDialog(
                        context,
                        { _, hour, minute -> store.update { it.copy(resetHour = hour, resetMinute = minute) } },
                        settings.resetHour,
                        settings.resetMinute,
                        true,
                    ).show()
                }) {
                    Text(
                        text = String.format(Locale.US, "%02d:%02d", settings.resetHour, settings.resetMinute),
                        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = Mono),
                    )
                }
            }

            SwitchRow(
                title = stringResource(R.string.settings_phone_tz),
                hint = stringResource(R.string.settings_phone_tz_hint),
                checked = offset == null,
                // Switching off starts from UTC+0, the field below sets the real offset.
                onChange = { phone -> store.update { it.copy(resetUtcOffsetMinutes = if (phone) null else 0) } },
            )

            if (offset != null) {
                DecimalField(
                    label = stringResource(R.string.settings_utc_offset),
                    hint = stringResource(R.string.settings_utc_hint),
                    value = offset / 60.0,
                    min = -18.0,
                    max = 18.0,
                    // The decimal keyboard has no minus sign on every phone.
                    keyboardType = KeyboardType.Text,
                    onValid = { hours -> store.update { it.copy(resetUtcOffsetMinutes = Math.round(hours * 60).toInt()) } },
                )
            }
        }
    }
}

@Composable
private fun BlockPage(settings: Settings, store: SettingsStore, onPickApps: () -> Unit) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ModeRow(
                title = R.string.mode_off,
                description = R.string.mode_off_desc,
                selected = settings.blockMode == BlockMode.OFF,
                onSelect = { store.update { it.copy(blockMode = BlockMode.OFF) } },
            )
            ModeRow(
                title = R.string.mode_soft,
                description = R.string.mode_soft_desc,
                selected = settings.blockMode == BlockMode.SOFT,
                onSelect = { store.update { it.copy(blockMode = BlockMode.SOFT) } },
            )
            ModeRow(
                title = R.string.mode_hard,
                description = R.string.mode_hard_desc,
                selected = settings.blockMode == BlockMode.HARD,
                onSelect = { store.update { it.copy(blockMode = BlockMode.HARD) } },
            )
        }
    }

    if (settings.blockMode == BlockMode.SOFT) {
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SwitchRow(
                    title = stringResource(R.string.settings_soft_in_percent),
                    hint = stringResource(R.string.settings_soft_in_percent_hint),
                    checked = settings.softLimitInPercent,
                    onChange = { v -> store.update { it.copy(softLimitInPercent = v) } },
                )

                // Each branch shows what the typed value comes to in the other unit.
                if (settings.softLimitInPercent) {
                    DecimalField(
                        label = stringResource(R.string.settings_soft_limit),
                        hint = stringResource(
                            R.string.settings_soft_resolved,
                            Format.bytes(settings.softLimitBytes, settings.binaryUnits),
                        ),
                        value = settings.softLimitPercent,
                        suffix = "%",
                        min = 0.0,
                        max = 100.0,
                        onValid = { v -> store.update { it.copy(softLimitPercent = v) } },
                    )
                } else {
                    val percentOfLimit = if (settings.limitBytes > 0L) {
                        settings.softLimitBytes * 100.0 / settings.limitBytes
                    } else {
                        0.0
                    }

                    DecimalField(
                        label = stringResource(R.string.settings_soft_limit),
                        hint = stringResource(
                            R.string.settings_soft_resolved_percent,
                            String.format(Locale.getDefault(), "%.1f", percentOfLimit),
                        ),
                        value = settings.softLimitGb,
                        suffix = settings.unitLabel,
                        min = 0.0,
                        onValid = { v -> store.update { it.copy(softLimitGb = v) } },
                    )
                }

                TallyButton(
                    text = stringResource(R.string.settings_allowed_apps, settings.allowedPackages.size),
                    onClick = onPickApps,
                    kind = ButtonKind.OUTLINE,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun NetworkPage(settings: Settings, store: SettingsStore) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ModeRow(
                title = R.string.ip_auto,
                description = R.string.ip_auto_desc,
                selected = settings.ipMode == IpMode.AUTO,
                onSelect = { store.update { it.copy(ipMode = IpMode.AUTO) } },
            )
            ModeRow(
                title = R.string.ip_v4,
                description = R.string.ip_v4_desc,
                selected = settings.ipMode == IpMode.IPV4,
                onSelect = { store.update { it.copy(ipMode = IpMode.IPV4) } },
            )
            ModeRow(
                title = R.string.ip_v6,
                description = R.string.ip_v6_desc,
                selected = settings.ipMode == IpMode.IPV6,
                onSelect = { store.update { it.copy(ipMode = IpMode.IPV6) } },
            )
            ModeRow(
                title = R.string.ip_both,
                description = R.string.ip_both_desc,
                selected = settings.ipMode == IpMode.BOTH,
                onSelect = { store.update { it.copy(ipMode = IpMode.BOTH) } },
            )
        }
    }

    Hint(stringResource(R.string.ip_apply_hint))
}

@Composable
private fun NotificationPage(settings: Settings, store: SettingsStore) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SwitchRow(
                title = stringResource(R.string.settings_show_counter),
                hint = null,
                checked = settings.showCounterInNotification,
                onChange = { v -> store.update { it.copy(showCounterInNotification = v) } },
            )

            SwitchRow(
                title = stringResource(R.string.settings_remind_vpn_off),
                hint = stringResource(R.string.settings_remind_vpn_off_hint),
                checked = settings.remindVpnOff,
                onChange = { v -> store.update { it.copy(remindVpnOff = v) } },
            )
        }
    }
}

@Composable
private fun BackgroundPage() {
    val context = LocalContext.current
    val c = Tally.colors

    var unrestricted by remember { mutableStateOf(BatteryStatus.isUnrestricted(context)) }
    var powerSave by remember { mutableStateOf(BatteryStatus.isPowerSaveOn(context)) }

    // The user changes these in the system settings and comes back.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        unrestricted = BatteryStatus.isUnrestricted(context)
        powerSave = BatteryStatus.isPowerSaveOn(context)
    }
    DisposableEffect(context) {
        val stop = BatteryStatus.listenPowerSave(context) {
            powerSave = BatteryStatus.isPowerSaveOn(context)
        }
        onDispose { stop() }
    }

    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StatusItem(
                title = stringResource(R.string.bg_battery_title),
                value = stringResource(if (unrestricted) R.string.bg_battery_ok else R.string.bg_battery_bad),
                good = unrestricted,
                actionLabel = stringResource(R.string.bg_open_app_settings),
                onAction = { BatteryStatus.openOptimizationSettings(context) },
            )
            HorizontalDivider(color = c.line)
            StatusItem(
                title = stringResource(R.string.bg_saver_title),
                value = stringResource(if (powerSave) R.string.bg_saver_on else R.string.bg_saver_off),
                good = !powerSave,
                actionLabel = stringResource(R.string.notice_settings),
                onAction = { BatteryStatus.openBatterySaverSettings(context) },
            )
        }
    }

    Hint(stringResource(R.string.bg_hint))
}

@Composable
private fun StatusItem(title: String, value: String, good: Boolean, actionLabel: String, onAction: () -> Unit) {
    val c = Tally.colors

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = if (good) c.okText else c.warnText,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        TextButton(onClick = onAction) { Text(actionLabel, style = MaterialTheme.typography.labelLarge) }
    }
}

@Composable
private fun AppearancePage(settings: Settings, store: SettingsStore) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ModeRow(
                title = R.string.theme_system,
                description = R.string.theme_system_desc,
                selected = settings.themeMode == ThemeMode.SYSTEM,
                onSelect = { store.update { it.copy(themeMode = ThemeMode.SYSTEM) } },
            )
            ModeRow(
                title = R.string.theme_light,
                description = R.string.theme_light_desc,
                selected = settings.themeMode == ThemeMode.LIGHT,
                onSelect = { store.update { it.copy(themeMode = ThemeMode.LIGHT) } },
            )
            ModeRow(
                title = R.string.theme_dark,
                description = R.string.theme_dark_desc,
                selected = settings.themeMode == ThemeMode.DARK,
                onSelect = { store.update { it.copy(themeMode = ThemeMode.DARK) } },
            )
        }
    }
}

@Composable
private fun AboutPage() {
    val context = LocalContext.current
    val c = Tally.colors
    val version = remember { appVersion(context) }

    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = version,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono),
                    color = c.muted,
                )
            }
            Text(text = stringResource(R.string.about_tagline), style = MaterialTheme.typography.bodyMedium)
            Text(
                text = stringResource(R.string.about_license),
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
        }
    }

    Panel(contentPadding = PaddingValues(0.dp)) {
        HubRow(
            title = stringResource(R.string.about_source),
            summary = SOURCE_URL,
            onClick = { openUrl(context, SOURCE_URL) },
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 22.dp), color = c.line)
        HubRow(
            title = stringResource(R.string.about_privacy),
            summary = stringResource(R.string.about_privacy_summary),
            onClick = { openUrl(context, PRIVACY_URL) },
        )
    }

    Hint(stringResource(R.string.about_credits))
}

// ---------------------------------------------------------------- building blocks

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = Tally.colors.muted,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun SwitchRow(title: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (hint != null) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = Tally.colors.muted)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ModeRow(title: Int, description: Int, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The whole row is the click target, so the button itself needs no handler.
        RadioButton(selected = selected, onClick = null)
        Column {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = stringResource(description),
                style = MaterialTheme.typography.bodySmall,
                color = Tally.colors.muted,
            )
        }
    }
}

// A number field that keeps what is being typed, and reports a value only when it parses
// and is in range. A half typed "3." counts as 3.
@Composable
private fun DecimalField(
    label: String,
    value: Double,
    onValid: (Double) -> Unit,
    suffix: String? = null,
    hint: String? = null,
    min: Double = 0.0,
    max: Double = 100_000.0,
    keyboardType: KeyboardType = KeyboardType.Decimal,
) {
    var text by remember { mutableStateOf(formatNumber(value)) }

    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed
            val parsed = typed.replace(',', '.').toDoubleOrNull()
            if (parsed != null && parsed >= min && parsed <= max) onValid(parsed)
        },
        label = { Text(label) },
        suffix = if (suffix != null) ({ Text(suffix) }) else null,
        supportingText = if (hint != null) ({ Text(hint) }) else null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = Modifier.fillMaxWidth(),
    )
}

// Edits a list of percents typed as "50, 75, 90".
@Composable
private fun PercentListField(label: String, hint: String, values: List<Int>, onValid: (List<Int>) -> Unit) {
    var text by remember { mutableStateOf(values.joinToString(", ")) }

    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed
            val parts = typed.split(',', ';', ' ').filter { it.isNotBlank() }
            val numbers = parts.mapNotNull { it.trim().toIntOrNull() }

            // Wait until every part is a number, so "5x" does not silently turn into "5".
            if (numbers.size == parts.size) onValid(numbers)
        },
        label = { Text(label) },
        supportingText = { Text(hint) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun formatNumber(v: Double): String =
    if (v == Math.rint(v) && Math.abs(v) < 1e9) v.toLong().toString() else v.toString()