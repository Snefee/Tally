package com.snefee.tally.ui

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.snefee.tally.R
import com.snefee.tally.data.AppBytes
import com.snefee.tally.data.DayRecord
import com.snefee.tally.data.SettingsStore
import com.snefee.tally.data.UsageStore
import com.snefee.tally.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

private const val CHART_DAYS = 7
private val BAR_AREA_HEIGHT = 120.dp

private class DayBar(val date: LocalDate, val bytes: Long)

private class AppLabel(val name: String, val icon: ImageBitmap?)

private class AppRow(val uid: Int, val bytes: AppBytes, val label: AppLabel?)

// Last week of usage as a bar chart, and the apps of the current period sorted by traffic.
@Composable
fun UsageScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { UsageStore.get(context) }
    val usage by store.usage.collectAsStateWithLifecycle()
    val apps by store.apps.collectAsStateWithLifecycle()
    val history by store.history.collectAsStateWithLifecycle()
    val settingsStore = remember { SettingsStore.get(context) }
    val settings by settingsStore.settings.collectAsStateWithLifecycle()

    val bars = buildBars(history, usage.sinceMillis, usage.totalBytes)

    // Names and icons are looked up once per set of uids, off the main thread.
    val uids = apps.keys
    val labels by produceState<Map<Int, AppLabel>>(emptyMap(), uids) {
        value = withContext(Dispatchers.Default) { uids.associateWith { loadLabel(context, it) } }
    }

    val rows = apps.entries
        .sortedByDescending { it.value.total }
        .map { AppRow(it.key, it.value, labels[it.key]) }
    val appsTotal = apps.values.sumOf { it.total }

    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.usage_title),
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    TextButton(onClick = onBack) { Text(stringResource(R.string.button_back)) }
                }
            }

            item { ChartCard(bars, settings.limitBytes, settings.binaryUnits) }

            item {
                Text(
                    text = stringResource(R.string.usage_apps_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            if (rows.isEmpty()) {
                item {
                    Text(stringResource(R.string.usage_apps_empty), style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                items(rows, key = { it.uid }) { row -> AppItem(row, appsTotal, settings.binaryUnits) }
            }
        }
    }
}

// Seven bars ending with the current period. Finished periods that start on the same
// calendar day (e.g. after a manual reset) are added together.
private fun buildBars(history: List<DayRecord>, currentSince: Long, currentBytes: Long): List<DayBar> {
    val zone = ZoneId.systemDefault()
    fun dayOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    val perDay = HashMap<LocalDate, Long>()
    for (record in history) {
        val day = dayOf(record.startMillis)
        perDay[day] = (perDay[day] ?: 0L) + record.bytes
    }
    val today = dayOf(currentSince)
    perDay[today] = (perDay[today] ?: 0L) + currentBytes

    return (CHART_DAYS - 1 downTo 0).map { back ->
        val day = today.minusDays(back.toLong())
        DayBar(day, perDay[day] ?: 0L)
    }
}

@Composable
private fun ChartCard(bars: List<DayBar>, limitBytes: Long, binary: Boolean) {
    val max = maxOf(bars.maxOf { it.bytes }, limitBytes, 1L)
    val over = MaterialTheme.colorScheme.error
    val normal = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.usage_chart_title), style = MaterialTheme.typography.titleMedium)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                for (bar in bars) {
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = chartValue(bar.bytes, binary),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                        // A thin stub for any non-zero day, so that small usage stays visible.
                        val fraction = if (bar.bytes <= 0L) 0f else (bar.bytes.toFloat() / max).coerceIn(0.02f, 1f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(BAR_AREA_HEIGHT)
                                .background(track, RoundedCornerShape(4.dp)),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(BAR_AREA_HEIGHT * fraction)
                                    .background(
                                        if (limitBytes > 0L && bar.bytes >= limitBytes) over else normal,
                                        RoundedCornerShape(4.dp),
                                    ),
                            )
                        }
                        Text(
                            text = bar.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.usage_chart_hint, Format.bytes(limitBytes, binary)),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// Chart labels in GB (or GiB) with one decimal, short enough to fit above a narrow bar.
private fun chartValue(bytes: Long, binary: Boolean): String {
    if (bytes <= 0L) return "0"
    val unit = if (binary) 1024.0 * 1024.0 * 1024.0 else 1_000_000_000.0
    val gb = bytes / unit
    return if (gb >= 0.1) String.format(Locale.US, "%.1f", gb) else "<0.1"
}

@Composable
private fun AppItem(row: AppRow, total: Long, binary: Boolean) {
    val percent = if (total > 0L) row.bytes.total * 100.0 / total else 0.0

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val icon = row.label?.icon
        if (icon != null) {
            Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(36.dp))
        } else {
            Box(modifier = Modifier.size(36.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.label?.name ?: "…",
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
            )
            Text(
                text = stringResource(
                    R.string.usage_app_split,
                    Format.bytes(row.bytes.download, binary),
                    Format.bytes(row.bytes.upload, binary),
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            Text(Format.bytes(row.bytes.total, binary), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = String.format(Locale.US, "%.1f%%", percent),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// Resolves a uid to an app name and icon. Shared uids and uids of other users have no
// launcher entry, they fall back to the package name or a generic label.
private fun loadLabel(context: Context, uid: Int): AppLabel {
    if (uid < 0) return AppLabel(context.getString(R.string.usage_unknown_app), null)

    val pm = context.packageManager
    try {
        val packages = pm.getPackagesForUid(uid)
        val first = packages?.firstOrNull()
        if (first != null) {
            val info = pm.getApplicationInfo(first, 0)
            val name = info.loadLabel(pm).toString()
            val icon = info.loadIcon(pm).toBitmap(96, 96).asImageBitmap()
            return AppLabel(if (packages.size > 1) "$name +${packages.size - 1}" else name, icon)
        }
    } catch (e: Exception) {
        // Falls through to the generic label.
    }

    // Uids below 10000 belong to the system, not to an installed app.
    if (uid == 1000) return AppLabel(context.getString(R.string.usage_android_system), null)
    if (uid in 0 until 10000) return AppLabel(context.getString(R.string.usage_system_service, uid), null)

    val fallback = try {
        pm.getNameForUid(uid)
    } catch (e: Exception) {
        null
    }
    return AppLabel(fallback ?: context.getString(R.string.usage_app_uid, uid), null)
}