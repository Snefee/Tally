package com.snefee.tally.ui

import android.text.format.DateUtils
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.snefee.tally.R
import com.snefee.tally.data.BlockMode
import com.snefee.tally.data.BlockState
import com.snefee.tally.data.DayRecord
import com.snefee.tally.data.EngineState
import com.snefee.tally.data.EngineStatus
import com.snefee.tally.data.ResetSchedule
import com.snefee.tally.data.Settings
import com.snefee.tally.data.SettingsStore
import com.snefee.tally.data.Usage
import com.snefee.tally.data.UsageStore
import com.snefee.tally.util.BatteryStatus
import com.snefee.tally.util.Format
import java.text.DateFormat
import java.time.format.TextStyle as DayStyle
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
    val history by remember { UsageStore.get(context).history }.collectAsStateWithLifecycle()
    val settings by remember { SettingsStore.get(context).settings }.collectAsStateWithLifecycle()

    var confirmReset by remember { mutableStateOf(false) }

    var unrestricted by remember { mutableStateOf(BatteryStatus.isUnrestricted(context)) }
    var powerSave by remember { mutableStateOf(BatteryStatus.isPowerSaveOn(context)) }
    var showBatteryPrompt by remember { mutableStateOf(BatteryStatus.shouldPrompt(context)) }

    // The user may change these in the system settings and come back.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        unrestricted = BatteryStatus.isUnrestricted(context)
        powerSave = BatteryStatus.isPowerSaveOn(context)
    }

    // Battery Saver can also be switched on from the quick settings while this screen is open.
    DisposableEffect(context) {
        val stop = BatteryStatus.listenPowerSave(context) {
            powerSave = BatteryStatus.isPowerSaveOn(context)
        }
        onDispose { stop() }
    }

    if (confirmReset) {
        AlertDialog(
            modifier = TallyDialogModifier,
            properties = TallyDialogProperties,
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

    if (showBatteryPrompt) {
        AlertDialog(
            modifier = TallyDialogModifier,
            properties = TallyDialogProperties,
            onDismissRequest = {
                BatteryStatus.markPrompted(context)
                showBatteryPrompt = false
            },
            title = { Text(stringResource(R.string.battery_prompt_title)) },
            text = { Text(stringResource(R.string.battery_prompt_text)) },
            confirmButton = {
                TextButton(onClick = {
                    BatteryStatus.markPrompted(context)
                    showBatteryPrompt = false
                    BatteryStatus.openOptimizationSettings(context)
                }) { Text(stringResource(R.string.battery_prompt_open)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    BatteryStatus.markPrompted(context)
                    showBatteryPrompt = false
                }) { Text(stringResource(R.string.battery_prompt_later)) }
            },
        )
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(horizontal = 20.dp),
        ) {
            Header(onOpenSettings)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                StatusRow(status)

                if (status.blockState != BlockState.NONE) {
                    val hard = status.blockState == BlockState.HARD
                    Banner(
                        kind = NoticeKind.BLOCK,
                        text = stringResource(if (hard) R.string.block_hard_banner else R.string.block_soft_banner),
                    )
                }
                if (powerSave) {
                    Banner(
                        kind = NoticeKind.WARNING,
                        text = stringResource(R.string.battery_saver_warning),
                        actionLabel = stringResource(R.string.notice_settings),
                        onAction = { BatteryStatus.openBatterySaverSettings(context) },
                    )
                }
                if (!unrestricted) {
                    Banner(
                        kind = NoticeKind.WARNING,
                        text = stringResource(R.string.battery_opt_warning),
                        actionLabel = stringResource(R.string.battery_opt_open),
                        onAction = { BatteryStatus.openOptimizationSettings(context) },
                    )
                }

                HeroCard(usage, settings)
                WeekCard(history, usage, settings, onOpenUsage)

                // The interface counters cannot be read on every phone, then there is nothing to compare.
                if (status.running && status.referenceUploadBytes != null) AccuracyCard(status)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (status.running) {
                    TallyButton(
                        text = stringResource(R.string.button_stop),
                        onClick = onStop,
                        kind = ButtonKind.OUTLINE,
                        modifier = Modifier.weight(2f),
                        glyph = { color -> StopGlyph(color) },
                    )
                } else {
                    TallyButton(
                        text = stringResource(R.string.button_start),
                        onClick = onStart,
                        kind = ButtonKind.PRIMARY,
                        modifier = Modifier.weight(2f),
                        glyph = { color -> PlayGlyph(color) },
                    )
                }
                TallyButton(
                    text = stringResource(R.string.button_reset_short),
                    onClick = { confirmReset = true },
                    kind = ButtonKind.QUIET,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- header and status

@Composable
private fun Header(onOpenSettings: () -> Unit) {
    val c = Tally.colors
    val settingsLabel = stringResource(R.string.button_settings)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LogoMark(c.text, c.accent)
            Text(text = stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        }

        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(c.surface)
                .semantics { contentDescription = settingsLabel }
                .clickable(role = Role.Button, onClick = onOpenSettings),
            contentAlignment = Alignment.Center,
        ) {
            SlidersIcon(c.text)
        }
    }
}

// Four tally strokes crossed by a fifth one.
@Composable
private fun LogoMark(stroke: Color, slash: Color) {
    Canvas(Modifier.size(26.dp)) {
        val s = size.width / 26f
        val width = 2.4f * s

        for (x in listOf(5f, 10.5f, 16f, 21.5f)) {
            drawLine(stroke, Offset(x * s, 5f * s), Offset(x * s, 21f * s), strokeWidth = width, cap = StrokeCap.Round)
        }
        drawLine(slash, Offset(2.5f * s, 18.5f * s), Offset(24f * s, 7f * s), strokeWidth = width, cap = StrokeCap.Round)
    }
}

@Composable
private fun SlidersIcon(color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val s = size.width / 24f
        val width = 1.8f * s

        fun line(x1: Float, x2: Float, y: Float) {
            drawLine(color, Offset(x1 * s, y * s), Offset(x2 * s, y * s), strokeWidth = width, cap = StrokeCap.Round)
        }
        line(4f, 13f, 7f)
        line(17f, 20f, 7f)
        line(4f, 7f, 17f)
        line(11f, 20f, 17f)
        drawCircle(color, radius = 2f * s, center = Offset(15f * s, 7f * s), style = Stroke(width))
        drawCircle(color, radius = 2f * s, center = Offset(9f * s, 17f * s), style = Stroke(width))
    }
}

@Composable
private fun StatusRow(status: EngineStatus) {
    val c = Tally.colors
    val counting = status.running && status.wifiUp

    val title = when {
        !status.running -> R.string.status_off
        status.wifiUp -> R.string.status_counting
        else -> R.string.status_waiting
    }

    val ip = when {
        status.ipv4 && status.ipv6 -> "IPv4+6"
        status.ipv6 -> "IPv6"
        else -> "IPv4"
    }
    val detail = when {
        counting -> "${status.wifiInterface ?: "?"} · $ip"
        status.running -> ""
        else -> stringResource(R.string.status_not_counting)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (counting) PulseDot() else IdleDot()
            Text(text = stringResource(title), style = MaterialTheme.typography.titleMedium)
        }
        Text(
            text = detail,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = Mono),
            color = c.muted,
        )
    }
}

// A dot with a ring that spreads out and fades, once every two seconds, while counting.
@Composable
private fun PulseDot() {
    val c = Tally.colors
    val transition = rememberInfiniteTransition(label = "pulse")
    val spread by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2000, easing = LinearOutSlowInEasing)),
        label = "ring",
    )

    Canvas(Modifier.size(10.dp)) {
        val r = size.width / 2f
        drawCircle(c.accent.copy(alpha = 0.5f * (1f - spread)), radius = r * (1f + 1.6f * spread))
        drawCircle(c.accent, radius = r)
    }
}

@Composable
private fun IdleDot() {
    val c = Tally.colors

    Canvas(Modifier.size(10.dp)) {
        val width = 2.dp.toPx()
        drawCircle(c.muted, radius = size.width / 2f - width / 2f, style = Stroke(width))
    }
}

// ---------------------------------------------------------------- banners

private enum class NoticeKind { BLOCK, WARNING }

@Composable
private fun Banner(
    kind: NoticeKind,
    text: String,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    val c = Tally.colors
    val container = if (kind == NoticeKind.BLOCK) c.dangerBanner else c.warnBanner
    val content = if (kind == NoticeKind.BLOCK) c.dangerBannerText else c.warnBannerText
    val icon = if (kind == NoticeKind.BLOCK) c.dangerBannerIcon else c.warnBannerIcon

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(container)
            .padding(start = 16.dp, end = if (actionLabel != null) 6.dp else 16.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NoticeIcon(kind, icon)
        Text(
            text = text,
            color = content,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null) {
            TextButton(
                onClick = onAction,
                colors = ButtonDefaults.textButtonColors(contentColor = icon),
            ) { Text(actionLabel, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
private fun NoticeIcon(kind: NoticeKind, color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val s = size.width / 24f
        val stroke = Stroke(width = 2f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)

        if (kind == NoticeKind.BLOCK) {
            drawCircle(color, radius = 9f * s, center = Offset(12f * s, 12f * s), style = stroke)
            drawLine(color, Offset(5.6f * s, 5.6f * s), Offset(18.4f * s, 18.4f * s), strokeWidth = 2f * s, cap = StrokeCap.Round)
        } else {
            val triangle = Path().apply {
                moveTo(12f * s, 3f * s)
                lineTo(22f * s, 21f * s)
                lineTo(2f * s, 21f * s)
                close()
            }
            drawPath(triangle, color, style = stroke)
            drawLine(color, Offset(12f * s, 10f * s), Offset(12f * s, 15f * s), strokeWidth = 2f * s, cap = StrokeCap.Round)
            drawCircle(color, radius = 1.1f * s, center = Offset(12f * s, 18f * s))
        }
    }
}

// ---------------------------------------------------------------- the usage card

@Composable
private fun HeroCard(usage: Usage, settings: Settings) {
    val c = Tally.colors
    val binary = settings.binaryUnits
    val limit = settings.limitBytes
    val ratio = if (limit > 0L) usage.totalBytes.toDouble() / limit else 0.0
    val percent = if (limit > 0L) (usage.totalBytes * 100L / limit).coerceAtMost(999L).toInt() else 0
    val left = (limit - usage.totalBytes).coerceAtLeast(0L)

    // The soft limiter has its own threshold, shown as a marker on the bar.
    val soft = settings.softLimitBytes
    val softMarker = if (settings.blockMode == BlockMode.SOFT && soft > 0L && limit > 0L && soft < limit) {
        (soft.toDouble() / limit).toFloat()
    } else {
        null
    }

    // The number counts up to the real value instead of jumping.
    val shown = remember { Animatable(0f) }
    LaunchedEffect(usage.totalBytes) {
        shown.animateTo(usage.totalBytes.toFloat(), tween(700, easing = FastOutSlowInEasing))
    }
    val (figure, unit) = bigFigure(shown.value.toDouble(), binary)

    val timeFormat = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    val dateTimeFormat = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    val since = (if (DateUtils.isToday(usage.sinceMillis)) timeFormat else dateTimeFormat)
        .format(Date(usage.sinceMillis))
    val nextReset = timeFormat.format(Date(ResetSchedule.nextBoundary(System.currentTimeMillis(), settings)))

    val limitText = Format.bytes(limit, binary)
    val rest = if (limit > 0L && usage.totalBytes >= limit) {
        stringResource(R.string.hero_limit_reached, limitText)
    } else {
        stringResource(R.string.hero_of_limit, limitText, Format.bytes(left, binary))
    }
    val summary = buildAnnotatedString {
        withStyle(SpanStyle(color = c.statusText(ratio), fontWeight = FontWeight.Bold)) { append("$percent%") }
        append(" ")
        append(rest)
    }

    Panel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            MonoLabel(stringResource(R.string.counted_label).uppercase(Locale.getDefault()))
            MonoLabel(stringResource(R.string.hero_since, since).uppercase(Locale.getDefault()))
        }

        Row(
            modifier = Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = figure,
                style = TextStyle(
                    fontFamily = Mono,
                    fontWeight = FontWeight.Medium,
                    fontSize = 68.sp,
                    letterSpacing = (-2.7).sp,
                ),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                text = unit,
                style = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 22.sp),
                color = c.muted,
                modifier = Modifier.alignByBaseline(),
            )
        }

        Text(
            text = summary,
            style = MaterialTheme.typography.bodyLarge,
            color = c.muted,
            modifier = Modifier.padding(top = 8.dp),
        )

        TickBar(
            ratio = ratio.toFloat(),
            softMarker = softMarker,
            softLabel = stringResource(R.string.hero_soft_label, Format.bytes(soft, binary)),
            modifier = Modifier.padding(top = 18.dp),
        )

        HorizontalDivider(modifier = Modifier.padding(top = 14.dp), color = c.line)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(
                    R.string.traffic_down_up,
                    Format.bytes(usage.downloadBytes, binary),
                    Format.bytes(usage.uploadBytes, binary),
                ),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono),
            )
            Text(
                text = stringResource(R.string.hero_resets, nextReset),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono),
                color = c.muted,
            )
        }
    }
}

@Composable
private fun MonoLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontFamily = Mono,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.9.sp,
        ),
        color = Tally.colors.muted,
        maxLines = 1,
    )
}

// Splits a size into the number and its unit, for the big figure.
private fun bigFigure(bytes: Double, binary: Boolean): Pair<String, String> {
    val base = if (binary) 1024.0 else 1000.0
    val units = if (binary) {
        arrayOf("B", "KiB", "MiB", "GiB", "TiB")
    } else {
        arrayOf("B", "kB", "MB", "GB", "TB")
    }

    var value = bytes
    var index = 0
    while (value >= base && index < units.lastIndex) {
        value /= base
        index++
    }

    val pattern = when {
        index == 0 -> "%.0f"
        value >= 100.0 -> "%.0f"
        value >= 10.0 -> "%.1f"
        else -> "%.2f"
    }
    return String.format(Locale.getDefault(), pattern, value) to units[index]
}

// ---------------------------------------------------------------- the week card

@Composable
private fun WeekCard(history: List<DayRecord>, usage: Usage, settings: Settings, onClick: () -> Unit) {
    val c = Tally.colors
    val limit = settings.limitBytes
    val bars = remember(history, usage.sinceMillis, usage.totalBytes) {
        weekBars(history, usage.sinceMillis, usage.totalBytes)
    }
    val scale = maxOf(bars.maxOf { it.bytes }.toDouble(), limit * 1.1, 1.0)

    Panel(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = stringResource(R.string.usage_chart_title), style = MaterialTheme.typography.titleSmall)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.week_details),
                    style = MaterialTheme.typography.labelLarge,
                    color = c.accent,
                )
                ChevronIcon(c.accent)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            bars.forEachIndexed { index, bar ->
                val today = index == bars.lastIndex
                val barRatio = if (limit > 0L) bar.bytes.toDouble() / limit else 0.0
                val fraction = if (bar.bytes <= 0L) 0f else (bar.bytes / scale).toFloat().coerceAtLeast(0.04f)

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    GrowingBar(
                        fraction = fraction,
                        color = c.status(barRatio),
                        index = index,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = bar.date.dayOfWeek.getDisplayName(DayStyle.NARROW, Locale.getDefault())
                            .uppercase(Locale.getDefault()),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = Mono,
                            fontWeight = if (today) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (today) c.accent else c.muted,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- accuracy check

@Composable
private fun AccuracyCard(status: EngineStatus) {
    val c = Tally.colors
    val referenceUp = status.referenceUploadBytes ?: return
    val referenceDown = status.referenceDownloadBytes ?: return
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono)

    Panel {
        Text(text = stringResource(R.string.accuracy_title), style = MaterialTheme.typography.titleSmall)

        Column(
            modifier = Modifier.padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(
                    R.string.accuracy_datacap,
                    Format.bytes(status.sessionDownloadBytes),
                    Format.bytes(status.sessionUploadBytes),
                ),
                style = mono,
            )
            Text(
                text = stringResource(
                    R.string.accuracy_interface,
                    status.wifiInterface ?: "?",
                    Format.bytes(referenceDown),
                    Format.bytes(referenceUp),
                ),
                style = mono,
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
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = Mono),
                )
            }

            Text(
                text = stringResource(R.string.accuracy_hint),
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
        }
    }
}

// ---------------------------------------------------------------- glyphs for the buttons

@Composable
private fun StopGlyph(color: Color) {
    Box(
        Modifier
            .size(11.dp)
            .background(color, RoundedCornerShape(3.dp)),
    )
}

@Composable
private fun PlayGlyph(color: Color) {
    Canvas(Modifier.size(14.dp)) {
        val s = size.width / 14f
        val triangle = Path().apply {
            moveTo(3f * s, 1.5f * s)
            lineTo(3f * s, 12.5f * s)
            lineTo(12f * s, 7f * s)
            close()
        }
        drawPath(triangle, color)
    }
}