package com.jlees.mibudget.ui.components

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.sp

import com.jlees.mibudget.ui.common.Sym

import com.jlees.mibudget.domain.ChartGeometry

import com.jlees.mibudget.ui.theme.readableOn
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.Surface
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.composed
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jlees.mibudget.data.ChartType
import com.jlees.mibudget.domain.Money
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.atan2

/** One wedge / bar. [key] is a category id (null = uncategorized). */
data class ChartSlice(val key: String?, val label: String, val value: Long, val color: Color)

/** The key of the slice that adds up the smallest categories when there are too many for a round chart. */
const val OTHER_SLICE = "__other__"

/** At most this many segments on the donut and pie (the rest add up to "Other"), so each one reads as a segment. */
private const val MAX_ROUND_SLICES = 10

/** The smallest a segment is drawn, in degrees: a donut segment needs room for its two round ends, a gap and a bit of colour. */
internal const val DONUT_MIN_DEG = 24f
private const val PIE_MIN_DEG = 12f

internal val shortDate = DateTimeFormatter.ofPattern("MMM d")

/**
 * The big, centered overview chart at the top of the Purchases tab. The total is shown by the
 * screen right underneath, so the chart itself focuses on the breakdown.
 * Tapping a slice/bar reports it so the screen can drill into that category.
 */
@Composable
fun SpendingChart(
    type: ChartType,
    slices: List<ChartSlice>,
    daily: List<Pair<LocalDate, Long>>,
    caption: String,
    onSliceClick: (ChartSlice) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Uncategorized has no colour of its own (Unspecified): it's drawn in the theme's outline
    val outline = MaterialTheme.colorScheme.outline
    val positive = remember(slices, outline) {
        slices.filter { it.value > 0 }.map { if (it.color == Color.Unspecified) it.copy(color = outline) else it }
    }
    val reduced = com.jlees.mibudget.ui.common.LocalReducedMotion.current
    val progress = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(positive, type, reduced) {
        if (reduced) {
            progress.snapTo(1f)
        } else {
            progress.snapTo(0f)
            // Drawn in on mi.'s enter spec. It replays on every month swipe, so it stays short (300ms, not 700).
            progress.animateTo(1f, com.jlees.mibudget.ui.common.Motion.enter(300))
        }
    }
    // Touch & hold a slice / ring to preview its category; keep holding and slide around to preview
    // others. Letting go ends the preview (a quick tap still opens the category).
    var preview by remember(positive, type) { mutableStateOf<ChartSlice?>(null) }
    val haptics = com.jlees.mibudget.ui.common.LocalHaptics.current
    val picker = SlicePreview(
        onStart = { s -> preview = s; haptics?.longPress() },
        onChange = { s -> preview = s; haptics?.tick() },
        onEnd = { preview = null },
    )
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        when (type) {
            ChartType.DONUT, ChartType.PIE -> {
                val donut = type == ChartType.DONUT
                // Biggest first; past MAX_ROUND_SLICES the smallest add up to one "Other" (not a category: not tappable).
                val otherColor = MaterialTheme.colorScheme.outline
                val round = remember(positive, otherColor) {
                    val sorted = positive.sortedByDescending { it.value }
                    val kept = ChartGeometry.keptCount(sorted.size, MAX_ROUND_SLICES)
                    if (kept == sorted.size) sorted
                    else sorted.take(kept) + ChartSlice(OTHER_SLICE, "Other", sorted.drop(kept).sumOf { it.value }, otherColor)
                }
                val sweeps = remember(round, donut) { ChartGeometry.sweeps(round.map { it.value }, if (donut) DONUT_MIN_DEG else PIE_MIN_DEG) }
                val onRoundClick: (ChartSlice) -> Unit = { if (it.key != OTHER_SLICE) onSliceClick(it) }
                Box(Modifier.fillMaxWidth(0.72f).widthIn(max = 280.dp).aspectRatio(1f), contentAlignment = Alignment.Center) {
                    PieCanvas(round, sweeps, donut, progress = { progress.value }, onSliceClick = onRoundClick, selected = preview, picker = picker)
                    val p = preview
                    when {
                        donut && p != null -> PreviewText(p, round, Modifier.fillMaxWidth(0.56f))
                        donut -> CenterCaption(round, caption)
                        p != null -> PreviewCard(p, round)
                    }
                }
                Spacer(Modifier.height(16.dp))
                Legend(round, Modifier.fillMaxWidth(), vertical = false, onSliceClick = onRoundClick, selected = preview)
            }
            ChartType.RADIAL -> {
                val rings = positive.sortedByDescending { it.value }.take(5)
                // Each ring is its category's share of all spending, not just of the five shown.
                val all = positive.sumOf { it.value }
                Box(Modifier.fillMaxWidth(0.72f).widthIn(max = 280.dp).aspectRatio(1f), contentAlignment = Alignment.Center) {
                    RingsCanvas(rings, all, { progress.value }, onSliceClick = onSliceClick, selected = preview, picker = picker)
                    preview?.let { PreviewCard(it, positive) }
                }
                Spacer(Modifier.height(16.dp))
                Legend(rings, Modifier.fillMaxWidth(), vertical = false, onSliceClick = onSliceClick, selected = preview)
            }
            ChartType.BARS -> Bars(positive.take(7), { progress.value }, onSliceClick)
            ChartType.TREND -> Column(Modifier.fillMaxWidth()) {
                TrendCanvas(daily, { progress.value }, Modifier.fillMaxWidth().height(200.dp))
                // beside the chart: the day with the least and the most spent
                ChartGeometry.extremes(daily)?.let { (low, high) ->
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Text("Lowest ${Money.format(low.second)} · ${low.first.format(shortDate)}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Text("Highest ${Money.format(high.second)} · ${high.first.format(shortDate)}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** Picks the chart style. The choice is saved app-wide, so every chart follows it and it survives restarts. */
@Composable
fun ChartTypeButton(current: ChartType, onType: (ChartType) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        FilledTonalIconButton(onClick = { open = true }) { Icon(chartIcon(current), "Chart style: ${current.label}") }
        com.jlees.mibudget.ui.common.MiMenu(expanded = open, onDismissRequest = { open = false }) {
            ChartType.entries.forEach { t ->
                DropdownMenuItem(
                    text = { Text(t.label) },
                    leadingIcon = { Icon(chartIcon(t), null) },
                    trailingIcon = { if (t == current) Icon(Sym.Check, null) },
                    onClick = { open = false; onType(t) },
                )
            }
        }
    }
}

fun chartIcon(t: ChartType): ImageVector = when (t) {
    ChartType.DONUT -> Sym.DonutLarge
    ChartType.PIE -> Sym.PieChart
    ChartType.BARS -> Sym.BarChart
    ChartType.TREND -> Sym.ShowChart
    ChartType.RADIAL -> Sym.DataUsage
}

@Composable
private fun CenterCaption(slices: List<ChartSlice>, caption: String) {
    // Constrained to the donut hole so long captions ellipsize instead of spilling onto the ring.
    Column(Modifier.fillMaxWidth(0.56f), horizontalAlignment = Alignment.CenterHorizontally) {
        val top = slices.firstOrNull()
        val total = slices.sumOf { it.value }
        if (top != null && total > 0) {
            // a light category colour (yellow) is moved toward the text colour until it reads, as in the preview
            Text("${top.value * 100 / total}%", style = MaterialTheme.typography.displaySmall, color = top.color.readableOn(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface), maxLines = 1)
            Text(top.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Text("biggest share", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        } else {
            Text(caption, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

/** Callbacks for touch-and-hold previews on the round charts. */
internal class SlicePreview(
    val onStart: (ChartSlice) -> Unit,
    val onChange: (ChartSlice) -> Unit,
    val onEnd: () -> Unit,
)

/**
 * Tap = [onTap] the slice under the finger. Touch & hold = preview it, then keep holding and drag
 * to preview whichever slice is under the finger ([pick] with start = false may be more forgiving,
 * e.g. by angle only). While previewing, the gesture is consumed so the list doesn't scroll; a drag
 * that starts before the hold kicks in is left alone, so the screen still scrolls normally.
 */
internal fun Modifier.slicePicker(
    key: Any?,
    pick: (pos: Offset, size: IntSize, start: Boolean) -> ChartSlice?,
    onTap: (ChartSlice) -> Unit,
    picker: SlicePreview,
): Modifier = composed {
    val currentPick by rememberUpdatedState(pick)
    val currentTap by rememberUpdatedState(onTap)
    val currentPicker by rememberUpdatedState(picker)
    pointerInput(key) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // 0 = still holding, 1 = lifted (tap), 2 = moved away / cancelled.
            var outcome = 0
            var last = down.position
            val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (outcome == 0) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    when {
                        c == null -> outcome = 2
                        !c.pressed -> { last = c.position; outcome = if (c.isConsumed) 2 else 1 }
                        (c.position - down.position).getDistance() > viewConfiguration.touchSlop -> outcome = 2
                    }
                }
            } == null
            if (outcome == 1) {
                currentPick(last, size, true)?.let(currentTap)
                return@awaitEachGesture
            }
            if (!held) return@awaitEachGesture
            var current = currentPick(down.position, size, true) ?: return@awaitEachGesture
            currentPicker.onStart(current)
            try {
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    c.consume()
                    if (!c.pressed) break
                    val s = currentPick(c.position, size, false)
                    if (s != null && s != current) {
                        current = s
                        currentPicker.onChange(s)
                    }
                }
            } finally {
                currentPicker.onEnd()
            }
        }
    }
}

/** Degrees clockwise from 12 o'clock to [pos], 0–360. */
internal fun angleAt(pos: Offset, size: IntSize): Float {
    val dx = pos.x - size.width / 2f
    val dy = pos.y - size.height / 2f
    var angle = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat() + 90f
    if (angle < 0) angle += 360f
    return angle
}

/** The slice at [angle] degrees from 12 o'clock, by the angles the slices are drawn at ([sweeps]). */
internal fun sliceAtAngle(angle: Float, slices: List<ChartSlice>, sweeps: List<Float>): ChartSlice? {
    if (slices.isEmpty()) return null
    var acc = 0f
    slices.forEachIndexed { i, s ->
        acc += sweeps[i]
        if (angle <= acc) return s
    }
    return slices.lastOrNull()
}

/** The category being previewed: its share, name and amount (inside the donut's hole). */
@Composable
private fun PreviewText(s: ChartSlice, slices: List<ChartSlice>, modifier: Modifier = Modifier) {
    val total = slices.sumOf { it.value }.coerceAtLeast(1)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "${s.value * 100 / total}%",
            style = MaterialTheme.typography.displaySmall,
            color = s.color.readableOn(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface),
            maxLines = 1,
        )
        Text(s.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text(Money.format(s.value), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** The same preview as a floating card, for the pie and rings (no hole to put it in). */
@Composable
private fun PreviewCard(s: ChartSlice, slices: List<ChartSlice>) {
    val total = slices.sumOf { it.value }.coerceAtLeast(1)
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = Modifier.widthIn(max = 200.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(s.color))
                Spacer(Modifier.width(6.dp))
                Text(s.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(Money.format(s.value), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text("${s.value * 100 / total}% of spending", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** Legend as small tonal pills (color dot, name, share), tappable to drill in. */
@Composable
fun Legend(
    slices: List<ChartSlice>,
    modifier: Modifier = Modifier,
    vertical: Boolean,
    onSliceClick: (ChartSlice) -> Unit,
    /** The category being previewed on the chart (its chip is highlighted). */
    selected: ChartSlice? = null,
) {
    val total = slices.sumOf { it.value }.coerceAtLeast(1)
    val items: @Composable () -> Unit = {
        slices.take(if (vertical) 6 else 12).forEach { s ->
            Row(
                Modifier
                    .padding(vertical = 3.dp)
                    .clip(CircleShape)
                    .background(if (s == selected) s.color.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surfaceContainerHigh)
                    // Compose widens small touch targets to 48 dp for taps; TalkBack reads it as a button.
                    .clickable(onClickLabel = "Show ${s.label}", role = androidx.compose.ui.semantics.Role.Button) { onSliceClick(s) }
                    .padding(start = 8.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(s.color))
                Spacer(Modifier.width(6.dp))
                Text(s.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = if (vertical) Modifier.weight(1f, fill = false) else Modifier.widthIn(max = 140.dp))
                Spacer(Modifier.width(6.dp))
                Text("${s.value * 100 / total}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (slices.size > 6 && vertical) Text("+${slices.size - 6} more", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
    }
    if (vertical) Column(modifier) { items() }
    else FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) { items() }
}
