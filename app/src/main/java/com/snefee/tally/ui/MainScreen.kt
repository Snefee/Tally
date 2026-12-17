package com.snefee.tally.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.snefee.tally.R
import com.snefee.tally.data.BlockMode
import com.snefee.tally.data.BlockState
import com.snefee.tally.data.EngineState
import com.snefee.tally.data.EngineStatus
import com.snefee.tally.data.ResetSchedule
import com.snefee.tally.data.Settings
import com.snefee.tally.data.SettingsStore
import com.snefee.tally.data.Usage
import com.snefee.tally.data.UsageStore
import com.snefee.tally.util.Format
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MainScreen(
    onStart: () -> Unit,
    onStop: () -> Unit,
    onReset: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenUsage: () -> Unit,
) {
    val context = LocalContext.current
    val status by EngineState.status.collectAsStateWithLifecycle()
    val usage by remember { UsageStore.get(context).usage }.collectAsStateWithLifecycle()
    val settings by remember { SettingsStore.get(context).settings }.collectAsStateWithLifecycle()

    var confirmReset by remember { mutableStateOf(false) }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.reset_confirm_title)) },
            text = { Text(stringResource(R.string.reset_confirm_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    onReset()
                }) { Text(stringResource(R.string.button_confirm_reset)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.button_cancel)) }
            },
        )
    }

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
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                )
                TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.button_settings)) }
            }

            if (status.blockState != BlockState.NONE) BlockBanner(status.blockState)

            StatusCard(status)
            UsageCard(usage, settings, onClick = onOpenUsage)

            // The interface counters cannot be read on every phone, then there is nothing to compare.
            if (status.running && status.referenceUploadBytes != null) AccuracyCard(status)

            // The two buttons share the full width, like the cards above.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (status.running) {
                    Button(onClick = onStop, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.button_stop))
                    }
                } else {
                    Button(onClick = onStart, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.button_start))
                    }
                }
                OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.button_reset))
                }
            }

            OutlinedButton(onClick = onOpenUsage, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.button_usage))
            }
        }
    }
}

@Composable
private fun BlockBanner(state: BlockState) {
    val hard = state == BlockState.HARD

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (hard) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.tertiaryContainer,
        ),
    ) {
        Text(
            text = stringResource(if (hard) R.string.block_hard_banner else R.string.block_soft_banner),
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.titleSmall,
        )
    }
}

@Composable
private fun StatusCard(status: EngineStatus) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(if (status.running) R.string.vpn_running else R.string.vpn_stopped),
                style = MaterialTheme.typography.titleMedium,
            )

            val wifiLine = when {
                !status.running -> stringResource(R.string.wifi_idle)
                status.wifiUp -> stringResource(R.string.wifi_counting, status.wifiInterface ?: "?")
                else -> stringResource(R.string.wifi_not_connected)
            }
            Text(text = wifiLine, style = MaterialTheme.typography.bodyMedium)

            if (status.running) {
                val stack = when {
                    status.ipv4 && status.ipv6 -> R.string.ip_stack_both
                    status.ipv6 -> R.string.ip_stack_v6
                    else -> R.string.ip_stack_v4
                }
                Text(text = stringResource(stack), style = MaterialTheme.typography.bodyMedium)

                Text(
                    text = stringResource(R.string.active_connections, status.activeConnections),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun UsageCard(usage: Usage, settings: Settings, onClick: () -> Unit) {
    val binary = settings.binaryUnits
    val limit = settings.limitBytes
    val ratio = if (limit > 0L) usage.totalBytes.toDouble() / limit else 0.0
    val percent = if (limit > 0L) (usage.totalBytes * 100L / limit).coerceAtMost(999L).toInt() else 0

    // The soft limiter has its own threshold, shown as a marker on the bar.
    val soft = settings.softLimitBytes
    val showSoft = settings.blockMode == BlockMode.SOFT && soft > 0L
    val softPercent = if (showSoft) (usage.totalBytes * 100L / soft).coerceAtMost(999L).toInt() else 0
    val softMarker = if (showSoft && limit > 0L) (soft.toDouble() / limit).toFloat() else null

    val dateFormat = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
    val since = dateFormat.format(Date(usage.sinceMillis))
    val nextReset = dateFormat.format(Date(ResetSchedule.nextBoundary(System.currentTimeMillis(), settings)))

    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.counted_label),
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                text = Format.bytes(usage.totalBytes, binary),
                style = MaterialTheme.typography.displaySmall,
            )
            Text(
                text = stringResource(
                    R.string.usage_of_limit,
                    Format.bytes(limit, binary),
                    percent,
                    Format.bytes((limit - usage.totalBytes).coerceAtLeast(0L), binary),
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (showSoft) {
                Text(
                    text = stringResource(R.string.usage_of_soft_limit, Format.bytes(soft, binary), softPercent),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            UsageBar(ratio = ratio, softMarker = softMarker)
            Text(
                text = stringResource(
                    R.string.traffic_down_up,
                    Format.bytes(usage.downloadBytes, binary),
                    Format.bytes(usage.uploadBytes, binary),
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = stringResource(R.string.counted_since, since),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = stringResource(R.string.next_reset, nextReset),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// Green up to 75% of the limit, yellow up to 90%, red above. With the soft limiter on, a
// marker shows where it starts and the part of the bar behind it is tinted.
@Composable
private fun UsageBar(ratio: Double, softMarker: Float?) {
    val color = when {
        ratio < 0.75 -> Color(0xFF43A047)
        ratio < 0.90 -> Color(0xFFFFB300)
        else -> Color(0xFFE53935)
    }
    val shape = RoundedCornerShape(6.dp)

    Box(
        modifier = Modifier
            .padding(vertical = 8.dp)
            .fillMaxWidth()
            .height(12.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (softMarker != null && softMarker < 1f) {
            // The zone where the soft limiter is active.
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(1f - softMarker.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.25f)),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth(ratio.coerceIn(0.0, 1.0).toFloat())
                .fillMaxHeight()
                .background(color),
        )

        if (softMarker != null && softMarker < 1f) {
            Box(
                modifier = Modifier.fillMaxWidth(softMarker.coerceIn(0f, 1f)).fillMaxHeight(),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.onSurface),
                )
            }
        }
    }
}

@Composable
private fun AccuracyCard(status: EngineStatus) {
    val referenceUp = status.referenceUploadBytes ?: return
    val referenceDown = status.referenceDownloadBytes ?: return

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.accuracy_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(
                    R.string.accuracy_datacap,
                    Format.bytes(status.sessionDownloadBytes),
                    Format.bytes(status.sessionUploadBytes),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(
                    R.string.accuracy_interface,
                    status.wifiInterface ?: "?",
                    Format.bytes(referenceDown),
                    Format.bytes(referenceUp),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )

            val counted = status.sessionUploadBytes + status.sessionDownloadBytes
            val reference = referenceUp + referenceDown
            if (reference > 0L) {
                val percent = (counted - reference) * 100.0 / reference
                Text(
                    text = stringResource(
                        R.string.accuracy_diff,
                        String.format(Locale.getDefault(), "%+.1f %%", percent),
                    ),
                    style = MaterialTheme.typography.titleSmall,
                )
            }

            Text(
                text = stringResource(R.string.accuracy_hint),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
