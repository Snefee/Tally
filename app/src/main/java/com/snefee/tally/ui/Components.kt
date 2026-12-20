package com.snefee.tally.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.snefee.tally.data.DayRecord
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import androidx.compose.ui.window.DialogProperties

// ---------------------------------------------------------------- panels and buttons

// The rounded block everything is laid out in. In the light theme it gets a hairline border.
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(22.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Tally.colors
    val shape = RoundedCornerShape(22.dp)

    var m = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(c.surface)
    if (!c.dark) m = m.border(1.dp, c.line, shape)
    if (onClick != null) m = m.clickable(onClick = onClick)

    Column(modifier = m.padding(contentPadding), content = content)
}

enum class ButtonKind { PRIMARY, OUTLINE, QUIET }

// A big button that shrinks a little while it is pressed.
@Composable
fun TallyButton(
    text: String,
    onClick: () -> Unit,
    kind: ButtonKind,
    modifier: Modifier = Modifier,
    glyph: (@Composable (Color) -> Unit)? = null,
) {
    val c = Tally.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, tween(120), label = "press")
    val shape = RoundedCornerShape(18.dp)

    val container = when (kind) {
        ButtonKind.PRIMARY -> c.text
        ButtonKind.OUTLINE -> Color.Transparent
        ButtonKind.QUIET -> if (c.dark) c.surface else c.raised
    }
    val content = when (kind) {
        ButtonKind.PRIMARY -> c.ground
        ButtonKind.OUTLINE -> c.text
        ButtonKind.QUIET -> c.muted
    }

    var m = modifier
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .height(56.dp)
        .clip(shape)
        .background(container)
    if (kind == ButtonKind.OUTLINE) m = m.border(1.5.dp, c.outline, shape)

    Row(
        modifier = m.clickable(
            interactionSource = interaction,
            indication = null,
            role = Role.Button,
            onClick = onClick,
        ),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) {
            glyph(content)
            Spacer(Modifier.width(10.dp))
        }
        Text(text = text, color = content, style = MaterialTheme.typography.titleMedium)
    }
}

// ---------------------------------------------------------------- icons

@Composable
fun ChevronIcon(color: Color, size: Dp = 14.dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        val path = Path().apply {
            moveTo(s * 0.375f, s * 0.21f)
            lineTo(s * 0.667f, s * 0.5f)
            lineTo(s * 0.375f, s * 0.79f)
        }
        drawPath(path, color, style = Stroke(width = s * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun BackArrowIcon(color: Color, size: Dp = 24.dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        val path = Path().apply {
            moveTo(s * 0.625f, s * 0.21f)
            lineTo(s * 0.333f, s * 0.5f)
            lineTo(s * 0.625f, s * 0.79f)
        }
        drawPath(path, color, style = Stroke(width = s * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// Title row of the inner screens: a back arrow and the name of the screen.
@Composable
fun ScreenHeader(title: String, backLabel: String, onBack: () -> Unit) {
    val c = Tally.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .semantics { contentDescription = backLabel }
                .clickable(role = Role.Button, onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            BackArrowIcon(c.text)
        }
        Text(text = title, style = MaterialTheme.typography.headlineMedium)
    }
}

// ---------------------------------------------------------------- the tick scale

private const val TICKS = 48

// The usage as 48 ticks, each one 2% of the limit. The ticks rise one after another when the
// bar appears or the value changes. A marker above the bar shows where the soft limiter starts.
@Composable
fun TickBar(ratio: Float, softMarker: Float?, softLabel: String, modifier: Modifier = Modifier) {
    val c = Tally.colors
    val target = ratio.coerceIn(0f, 1f) * TICKS
    val filled = remember { Animatable(0f) }
    LaunchedEffect(target) { filled.animateTo(target, tween(700, easing = FastOutSlowInEasing)) }

    val barHeight = 28.dp
    val topSpace = if (softMarker != null) 28.dp else 0.dp

    BoxWithConstraints(modifier = modifier.fillMaxWidth().height(barHeight + topSpace)) {
        val width = maxWidth

        Canvas(Modifier.fillMaxWidth().height(barHeight + topSpace)) {
            val gap = 3.dp.toPx()
            val tickWidth = (size.width - gap * (TICKS - 1)) / TICKS
            val top = topSpace.toPx()
            val height = barHeight.toPx()
            val corner = CornerRadius(2.dp.toPx())

            for (i in 0 until TICKS) {
                val position = (i + 1f) / TICKS
                val color = c.status(position.toDouble())
                val x = i * (tickWidth + gap)

                drawRoundRect(c.tickOff, Offset(x, top), Size(tickWidth, height), corner)

                // The tick at the front of the bar is only partly risen.
                val risen = (filled.value - i).coerceIn(0f, 1f)
                if (risen > 0f) {
                    val h = height * risen
                    drawRoundRect(color, Offset(x, top + height - h), Size(tickWidth, h), corner)
                }
            }

            if (softMarker != null) {
                val x = softMarker.coerceIn(0f, 1f) * size.width
                drawLine(
                    color = c.text,
                    start = Offset(x, top - 8.dp.toPx()),
                    end = Offset(x, top + height + 4.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }

        if (softMarker != null) {
            val align = when {
                softMarker > 0.7f -> Alignment.TopEnd
                softMarker < 0.3f -> Alignment.TopStart
                else -> Alignment.TopCenter
            }
            // A zero width box on the marker, the label hangs off it to the side that has room.
            Box(
                modifier = Modifier
                    .offset(x = width * softMarker.coerceIn(0f, 1f))
                    .width(0.dp),
                contentAlignment = align,
            ) {
                Text(
                    text = softLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = Mono),
                    color = c.text,
                    softWrap = false,
                    modifier = Modifier.wrapContentWidth(align = Alignment.CenterHorizontally, unbounded = true),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- one week of usage

class WeekDay(val date: LocalDate, val bytes: Long)

// Seven days ending with the current period. Finished periods that start on the same calendar
// day (for example after a manual reset) are added together.
fun weekBars(history: List<DayRecord>, currentSince: Long, currentBytes: Long, days: Int = 7): List<WeekDay> {
    val zone = ZoneId.systemDefault()
    fun dayOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    val perDay = HashMap<LocalDate, Long>()
    for (record in history) {
        val day = dayOf(record.startMillis)
        perDay[day] = (perDay[day] ?: 0L) + record.bytes
    }
    val today = dayOf(currentSince)
    perDay[today] = (perDay[today] ?: 0L) + currentBytes

    return (days - 1 downTo 0).map { back ->
        val day = today.minusDays(back.toLong())
        WeekDay(day, perDay[day] ?: 0L)
    }
}

// A column of the week chart that grows from the bottom, a little later for each day.
@Composable
fun GrowingBar(fraction: Float, color: Color, index: Int, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val grow by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(500, delayMillis = index * 50, easing = FastOutSlowInEasing),
        label = "bar",
    )

    Canvas(modifier) {
        val h = size.height * fraction.coerceIn(0f, 1f) * grow
        drawRoundRect(
            color = color,
            topLeft = Offset(0f, size.height - h),
            size = Size(size.width, h),
            cornerRadius = CornerRadius(4.dp.toPx()),
        )
    }
}

// Some phone makers ship a dialog style without side margins, so the platform width is
// turned off and the margin is added here.
val TallyDialogProperties = DialogProperties(usePlatformDefaultWidth = false)
val TallyDialogModifier: Modifier = Modifier.padding(horizontal = 24.dp)