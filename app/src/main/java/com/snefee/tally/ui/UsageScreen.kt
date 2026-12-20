package com.snefee.tally.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.snefee.tally.R
import com.snefee.tally.data.AppBytes
import com.snefee.tally.data.SettingsStore
import com.snefee.tally.data.UsageStore
import com.snefee.tally.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.format.TextStyle
import java.util.Locale

private val CHART_HEIGHT = 130.dp

private class AppLabel(val name: String, val icon: ImageBitmap?)

private class AppRow(val uid: Int, val bytes: AppBytes, val label: AppLabel?)

// Last week of usage as a bar chart, and the apps of the current period sorted by traffic.
@Composable
fun UsageScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val c = Tally.colors
    val store = remember { UsageStore.get(context) }
    val usage by store.usage.collectAsStateWithLifecycle()
    val apps by store.apps.collectAsStateWithLifecycle()
    val history by store.history.collectAsStateWithLifecycle()
    val settingsStore = remember { SettingsStore.get(context) }
    val settings by settingsStore.settings.collectAsStateWithLifecycle()

    val bars = remember(history, usage.sinceMillis, usage.totalBytes) {
        weekBars(history, usage.sinceMillis, usage.totalBytes)
    }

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
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                ScreenHeader(
                    title = stringResource(R.string.usage_title),
                    backLabel = stringResource(R.string.button_back),
                    onBack = onBack,
                )
            }

            item { ChartCard(bars, settings.limitBytes, settings.binaryUnits) }

            item {
                Text(
                    text = stringResource(R.string.usage_apps_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
            }

            if (rows.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.usage_apps_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.muted,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            } else {
                items(rows, key = { it.uid }) { row -> AppItem(row, appsTotal, settings.binaryUnits) }
            }
        }
    }
}

@Composable
private fun ChartCard(bars: List<WeekDay>, limitBytes: Long, binary: Boolean) {
    val c = Tally.colors

    // A little room above the limit line, so a day over the limit still fits in the chart.
    val scale = maxOf(bars.maxOf { it.bytes }.toDouble(), limitBytes * 1.15, 1.0)
    val limitFraction = (limitBytes / scale).toFloat().coerceIn(0f, 1f)

    Panel {
        Text(text = stringResource(R.string.usage_chart_title), style = MaterialTheme.typography.titleSmall)

        // The amounts above the bars.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (bar in bars) {
                Text(
                    text = chartValue(bar.bytes, binary),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = Mono),
                    color = c.muted,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .height(CHART_HEIGHT),
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                bars.forEachIndexed { index, bar ->
                    val ratio = if (limitBytes > 0L) bar.bytes.toDouble() / limitBytes else 0.0
                    // A thin stub for any non-zero day, so that small usage stays visible.
                    val fraction = if (bar.bytes <= 0L) 0f else (bar.bytes / scale).toFloat().coerceAtLeast(0.03f)

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(c.tickOff, RoundedCornerShape(5.dp)),
                    ) {
                        GrowingBar(
                            fraction = fraction,
                            color = c.status(ratio),
                            index = index,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // The daily limit, drawn over the bars.
            Canvas(Modifier.fillMaxSize()) {
                val y = size.height * (1f - limitFraction)
                drawLine(
                    color = c.text,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 7.dp.toPx())),
                )
            }
        }

        // The days under the bars, today in the accent color.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            bars.forEachIndexed { index, bar ->
                val today = index == bars.lastIndex

                Text(
                    text = bar.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = Mono,
                        fontWeight = if (today) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (today) c.accent else c.muted,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
            }
        }

        Text(
            text = stringResource(R.string.usage_chart_hint, Format.bytes(limitBytes, binary)),
            style = MaterialTheme.typography.bodySmall,
            color = c.muted,
            modifier = Modifier.padding(top = 14.dp),
        )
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
    val c = Tally.colors
    val share = if (total > 0L) row.bytes.total.toDouble() / total else 0.0

    Panel(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val icon = row.label?.icon
            if (icon != null) {
                Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(38.dp))
            } else {
                Box(modifier = Modifier.size(38.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.label?.name ?: "…",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                )
                Text(
                    text = stringResource(
                        R.string.usage_app_split,
                        Format.bytes(row.bytes.download, binary),
                        Format.bytes(row.bytes.upload, binary),
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono),
                    color = c.muted,
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = Format.bytes(row.bytes.total, binary),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono),
                )
                Text(
                    text = String.format(Locale.US, "%.1f%%", share * 100.0),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono),
                    color = c.muted,
                )
            }
        }

        // How much of all the traffic this app is.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .height(4.dp)
                .background(c.tickOff, RoundedCornerShape(2.dp)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(share.toFloat().coerceIn(0.01f, 1f))
                    .background(c.accent, RoundedCornerShape(2.dp)),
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