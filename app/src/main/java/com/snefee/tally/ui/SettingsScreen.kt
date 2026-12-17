package com.snefee.tally.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.snefee.tally.R
import com.snefee.tally.data.BlockMode
import com.snefee.tally.data.IpMode
import com.snefee.tally.data.Settings
import com.snefee.tally.data.SettingsStore
import com.snefee.tally.util.Format

@Composable
fun SettingsScreen(onBack: () -> Unit, onPickApps: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SettingsStore.get(context) }
    val settings by store.settings.collectAsStateWithLifecycle()

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                )
                TextButton(onClick = onBack) { Text(stringResource(R.string.button_back)) }
            }

            LimitSection(settings, store)
            HorizontalDivider()
            ResetSection(settings, store)
            HorizontalDivider()
            NetworkSection(settings, store)
            HorizontalDivider()
            BlockSection(settings, store, onPickApps)
            HorizontalDivider()
            NotificationSection(settings, store)
        }
    }
}

// ---------------------------------------------------------------- sections

@Composable
private fun LimitSection(settings: Settings, store: SettingsStore) {
    SectionTitle(R.string.settings_section_limit)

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

@Composable
private fun ResetSection(settings: Settings, store: SettingsStore) {
    val context = LocalContext.current

    SectionTitle(R.string.settings_section_reset)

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
            Text(String.format("%02d:%02d", settings.resetHour, settings.resetMinute))
        }
    }

    val offset = settings.resetUtcOffsetMinutes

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

@Composable
private fun BlockSection(settings: Settings, store: SettingsStore, onPickApps: () -> Unit) {
    SectionTitle(R.string.settings_section_block)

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

    if (settings.blockMode == BlockMode.SOFT) {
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
                    String.format("%.1f", percentOfLimit),
                ),
                value = settings.softLimitGb,
                suffix = settings.unitLabel,
                min = 0.0,
                onValid = { v -> store.update { it.copy(softLimitGb = v) } },
            )
        }

        OutlinedButton(onClick = onPickApps, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.settings_allowed_apps, settings.allowedPackages.size))
        }
    }
}

@Composable
private fun NetworkSection(settings: Settings, store: SettingsStore) {
    SectionTitle(R.string.settings_section_network)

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

    Text(stringResource(R.string.ip_apply_hint), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun NotificationSection(settings: Settings, store: SettingsStore) {
    SectionTitle(R.string.settings_section_notification)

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

// ---------------------------------------------------------------- building blocks

@Composable
private fun SectionTitle(textRes: Int) {
    Text(
        text = stringResource(textRes),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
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
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall)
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
            Text(stringResource(description), style = MaterialTheme.typography.bodySmall)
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