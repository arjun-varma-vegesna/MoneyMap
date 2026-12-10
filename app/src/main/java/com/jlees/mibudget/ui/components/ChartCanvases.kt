// The charts' drawing: the pie, donut rings, bars and trend line, and finding the slice under a finger.
package com.jlees.mibudget.ui.components

import androidx.compose.ui.text.drawText
import androidx.compose.ui.input.pointer.pointerInput

import com.jlees.mibudget.domain.ChartGeometry

import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.asin
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jlees.mibudget.domain.Money
import java.time.LocalDate
import kotlin.math.min

/** Which slice (if any) sits at [pos], by angle from 12 o'clock. */
private fun sliceAt(pos: Offset, size: IntSize, slices: List<ChartSlice>, sweeps: List<Float>, hole: Float): ChartSlice? {
    val c = Offset(size.width / 2f, size.height / 2f)
    val r = min(size.width, size.height) / 2f
    val dist = (pos - c).getDistance()
    if (dist > r || dist < r * hole) return null
    return sliceAtAngle(angleAt(pos, size), slices, sweeps)
}

private fun pointOn(center: Offset, radius: Float, degrees: Float): Offset {
    val rad = Math.toRadians(degrees.toDouble())
    return Offset(center.x + radius * cos(rad).toFloat(), center.y + radius * sin(rad).toFloat())
}

/**
 * Donut / pie in the Material 3 Expressive style:
 *  • donut: a thick ring of separate, fully rounded segments with clear gaps (like Material's
 *    segmented progress indicators); shares too small for a segment become dots so they're never lost;
 *  • pie: wedges pulled slightly apart, each with softly rounded corners.
 */
@Composable
internal fun PieCanvas(
    slices: List<ChartSlice>,
    /** Each slice's angle (proportional, but never too small to draw; see ChartGeometry.sweeps). */
    sweeps: List<Float>,
    donut: Boolean,
    progress: () -> Float,
    onSliceClick: (ChartSlice) -> Unit,
    selected: ChartSlice?,
    picker: SlicePreview,
) {
    val total = slices.sumOf { it.value }.toFloat()
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    val density = LocalDensity.current
    val gapPx = with(density) { 4.dp.toPx() }
    val cornerPx = with(density) { 10.dp.toPx() }
    val popPx = with(density) { 6.dp.toPx() }
    val wedgePath = remember { Path() }
    // While previewing, the other slices fade back so the picked one stands out.
    fun colorOf(s: ChartSlice) = if (selected != null && s != selected) s.color.copy(alpha = 0.3f) else s.color
    Canvas(
        Modifier
            .fillMaxSize()
            .slicePicker(
                key = slices to donut,
                pick = { pos, size, start ->
                    if (start) sliceAt(pos, size, slices, sweeps, hole = if (donut) 0.6f else 0f)
                    else {
                        // Sliding around: only the angle matters, wherever the finger is — except
                        // right at the middle, where the angle jumps around.
                        val c = Offset(size.width / 2f, size.height / 2f)
                        if ((pos - c).getDistance() < min(size.width, size.height) * 0.08f) null
                        else sliceAtAngle(angleAt(pos, size), slices, sweeps)
                    }
                },
                onTap = onSliceClick,
                picker = picker,
            )
    ) {
        val d = min(size.width, size.height)
        val center = Offset(size.width / 2f, size.height / 2f)
        val p = progress()
        if (donut) {
            val stroke = d * 0.13f
            val radius = (d - stroke) / 2f
            val arcTopLeft = Offset(center.x - radius, center.y - radius)
            val arcSize = Size(radius * 2, radius * 2)
            // No track behind the segments — only an empty ring when there's nothing to show.
            if (total <= 0f) {
                drawArc(empty, 0f, 360f, false, arcTopLeft, arcSize, style = Stroke(stroke))
                return@Canvas
            }
            // Each rounded cap pokes stroke/2 past the arc's end: leave room for both caps plus a gap.
            val capDeg = Math.toDegrees((stroke / 2f / radius).toDouble()).toFloat()
            val gapDeg = Math.toDegrees((gapPx / radius).toDouble()).toFloat()
            val trim = if (slices.size > 1) capDeg * 2 + gapDeg else 0f
            // Every segment is at least DONUT_MIN_DEG wide (room for its round ends, the gap and some colour), so small
            // categories are short segments like the rest rather than blobs. While it grows in, a segment appears once
            // there's room for it.
            var start = -90f
            slices.forEachIndexed { i, s ->
                val sweep = sweeps[i] * p
                val visible = sweep - trim
                if (trim == 0f) drawArc(colorOf(s), start, sweep, false, arcTopLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                else if (visible > 0f) drawArc(colorOf(s), start + trim / 2, visible.coerceAtLeast(0.1f), false, arcTopLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                start += sweep
            }
        } else {
            val radius = d / 2f
            if (total <= 0f) {
                drawCircle(empty, radius, center)
                return@Canvas
            }
            var start = -90f
            slices.forEachIndexed { i, s ->
                val sweep = sweeps[i] * p
                if (sweep > 0f) {
                    val hasWedge = if (slices.size == 1 || sweep >= 359.9f) {
                        wedgePath.reset()
                        wedgePath.addOval(Rect(center, radius))
                        true
                    } else roundedWedge(center, radius, start, sweep, gapPx, cornerPx, wedgePath)
                    if (hasWedge) {
                        if (s == selected && slices.size > 1) {
                            // The previewed wedge pops out a little.
                            val out = pointOn(Offset.Zero, popPx, start + sweep / 2f)
                            translate(out.x, out.y) { drawPath(wedgePath, colorOf(s)) }
                        } else drawPath(wedgePath, colorOf(s))
                    }
                }
                start += sweep
            }
        }
    }
}

/**
 * One pie wedge with a constant-width gap to its neighbours and every corner rounded (the tip at
 * the center and both outer corners), Material 3 Expressive style. Returns null when the wedge is
 * too thin to draw.
 */
private fun roundedWedge(center: Offset, radius: Float, startDeg: Float, sweepDeg: Float, gap: Float, corner: Float, out: Path): Boolean {
    val half = gap / 2f
    // Trim the outer arc so the gap is the same width all the way out.
    val trim = Math.toDegrees(asin((half / radius).coerceAtMost(1f).toDouble())).toFloat()
    val a0 = startDeg + trim
    val a1 = startDeg + sweepDeg - trim
    if (a1 <= a0) return false
    // Tip: where the two edges (each moved half a gap inward) meet. Wide wedges keep the center.
    val tipDistance = if (sweepDeg < 180f) (half / sin(Math.toRadians(sweepDeg / 2.0)).toFloat()).coerceAtMost(radius * 0.5f) else 0f
    val tip = pointOn(center, tipDistance, startDeg + sweepDeg / 2f)
    val p1 = pointOn(center, radius, a0)
    val p2 = pointOn(center, radius, a1)
    val edge = (p1 - tip).getDistance()
    if (edge <= 0f) return false
    val d1 = (p1 - tip) / edge
    val d2 = (p2 - tip) / (p2 - tip).getDistance()
    val arcLength = Math.toRadians((a1 - a0).toDouble()).toFloat() * radius
    val r = minOf(corner, edge * 0.35f, arcLength * 0.35f)
    val rTip = minOf(corner * 0.6f, edge * 0.3f)
    val rDeg = Math.toDegrees((r / radius).toDouble()).toFloat()
    val tipOut = tip + d1 * rTip
    val tipIn = tip + d2 * rTip
    val bounds = Rect(center, radius)
    out.reset()
    out.apply {
        moveTo(tipOut.x, tipOut.y)
        val beforeP1 = p1 - d1 * r
        lineTo(beforeP1.x, beforeP1.y)
        val afterP1 = pointOn(center, radius, a0 + rDeg)
        quadraticTo(p1.x, p1.y, afterP1.x, afterP1.y)
        arcTo(bounds, a0 + rDeg, (a1 - a0) - rDeg * 2, forceMoveTo = false)
        val afterP2 = p2 - d2 * r
        quadraticTo(p2.x, p2.y, afterP2.x, afterP2.y)
        lineTo(tipIn.x, tipIn.y)
        quadraticTo(tip.x, tip.y, tipOut.x, tipOut.y)
        close()
    }
    return true
}

/**
 * Concentric rings, one per top category, styled like Material 3 Expressive circular progress
 * indicators: a rounded indicator showing the category's share, a gap, then a tonal track in
 * the ring's own color.
 */
@Composable
internal fun RingsCanvas(
    slices: List<ChartSlice>,
    /** All spending; each ring shows its slice's share of it. */
    total: Long,
    progress: () -> Float,
    onSliceClick: (ChartSlice) -> Unit,
    selected: ChartSlice?,
    picker: SlicePreview,
) {
    val sum = total.toFloat()
    val gapPx = with(LocalDensity.current) { 4.dp.toPx() }
    Canvas(
        Modifier
            .fillMaxSize()
            .slicePicker(
                key = slices,
                pick = { pos, size, start ->
                    // Each ring is a band of the radius (same layout as the drawing below).
                    val d = min(size.width, size.height).toFloat()
                    val n = slices.size.coerceAtLeast(1)
                    val band = d / 2f * 0.8f / n
                    val dist = (pos - Offset(size.width / 2f, size.height / 2f)).getDistance()
                    val i = ((d / 2f - dist) / band).toInt()
                    when {
                        dist <= d / 2f && i in slices.indices -> slices[i]
                        // Sliding past the outer or inner ring keeps the nearest one.
                        !start && dist > d / 2f -> slices.firstOrNull()
                        !start && i >= slices.size -> slices.lastOrNull()
                        else -> null
                    }
                },
                onTap = onSliceClick,
                picker = picker,
            )
    ) {
        val d = min(size.width, size.height)
        val center = Offset(size.width / 2f, size.height / 2f)
        val p = progress()
        val n = slices.size.coerceAtLeast(1)
        // Rings fill the outer ~80% of the radius with space between them; the middle stays open.
        val band = d / 2f * 0.8f / n
        val stroke = band * 0.7f
        slices.forEachIndexed { i, s ->
            val radius = d / 2f - stroke / 2f - i * band
            val tl = Offset(center.x - radius, center.y - radius)
            val sz = Size(radius * 2, radius * 2)
            val sweep = if (sum > 0f) 360f * (s.value / sum) * p else 0f
            val capDeg = Math.toDegrees((stroke / 2f / radius).toDouble()).toFloat()
            val gapDeg = Math.toDegrees((gapPx / radius).toDouble()).toFloat()
            // Visible extents (caps included): indicator from 12 o'clock to the share's angle, then a
            // gap, then the track around to just before 12 o'clock again.
            // While previewing, the other rings fade back so the picked one stands out.
            val dim = selected != null && s != selected
            val color = if (dim) s.color.copy(alpha = 0.3f) else s.color
            // A share too small for an arc still shows as a round dot at 12 o'clock (one round end's worth each side),
            // and the track starts after what's actually drawn, so the two never overlap.
            val shown = if (sweep > 0f) maxOf(sweep, capDeg * 2) else 0f
            if (shown < 360f - 0.5f) {
                val trackStart = -90f + shown + gapDeg + capDeg
                val trackSweep = 360f - shown - gapDeg * 2 - capDeg * 2
                if (trackSweep > 0f) drawArc(s.color.copy(alpha = if (dim) 0.1f else 0.24f), trackStart, trackSweep, false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            if (shown > 0f) {
                drawArc(color, -90f + capDeg, (shown - capDeg * 2).coerceAtLeast(0.1f), false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
    }
}

@Composable
internal fun Bars(slices: List<ChartSlice>, progress: () -> Float, onSliceClick: (ChartSlice) -> Unit) {
    val max = slices.maxOfOrNull { it.value }?.toFloat() ?: 1f
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        slices.forEach { s ->
            val share = s.value / max
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onSliceClick(s) }) {
                Row {
                    Text(s.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Money.format(s.value), style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(4.dp))
                // Draw track + animated bar in draw phase so progress() never triggers per-frame recomposition or relayout.
                Canvas(Modifier.fillMaxWidth().height(12.dp)) {
                    val trackR = androidx.compose.ui.geometry.CornerRadius(size.height / 2f, size.height / 2f)
                    drawRoundRect(trackColor, cornerRadius = trackR)
                    val fillW = size.width * (share * progress()).coerceIn(0.02f, 1f)
                    val fillR = min(fillW, size.height) / 2f
                    drawRoundRect(s.color, size = Size(fillW, size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(fillR, fillR))
                }
            }
        }
        if (slices.isEmpty()) Text("No spending in this period", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The month's running total as a line: primary, 2dp, round caps, with a gradient of the line colour under it (25% to
 * 0), a dot per day (smaller past 60), the latest circled; dashed grid lines with their values at the left (44 wide)
 * and the first and last dates under a solid baseline. Touch: a line at the finger, a dot on the line and a tooltip
 * with that day's total, above the point (below it when there's no room).
 */
@Composable
internal fun TrendCanvas(daily: List<Pair<LocalDate, Long>>, progress: () -> Float, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val line = cs.primary
    val grid = cs.outlineVariant
    val label = cs.onSurfaceVariant
    val density = LocalDensity.current
    val cumulative = remember(daily) { var acc = 0L; daily.map { acc += it.second; acc } }
    val steps = remember(cumulative) { ChartGeometry.gridSteps(maxOf(cumulative.maxOrNull() ?: 0L, 0L)) }
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = label)
    // Pre-measure static grid & axis labels and reuse Path/PathEffect instances so animation frames do zero text shaping.
    val stepLabels = remember(steps, labelStyle) { steps.map { it to measurer.measure(Money.formatCompact(it), labelStyle) } }
    val firstLabel = remember(daily, labelStyle) { if (daily.size >= 2) measurer.measure(daily.first().first.format(shortDate), labelStyle) else null }
    val lastLabel = remember(daily, labelStyle) { if (daily.size >= 2) measurer.measure(daily.last().first.format(shortDate), labelStyle) else null }
    val dash = remember(density) {
        val d = with(density) { 6.dp.toPx() }
        androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(d, d))
    }
    val path = remember { Path() }
    val fill = remember { Path() }
    var touch by remember(daily) { mutableStateOf<Int?>(null) }
    Canvas(
        modifier.pointerInput(daily) {
            fun index(x: Float): Int? {
                if (cumulative.size < 2) return null
                val left = 44.dp.toPx()
                return (((x - left) / (size.width - left)) * (cumulative.size - 1)).toInt().coerceIn(0, cumulative.size - 1)
            }
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    val c = e.changes.firstOrNull() ?: continue
                    touch = if (c.pressed) index(c.position.x) else null
                }
            }
        }
    ) {
        val left = 44.dp.toPx()
        val top = 6.dp.toPx()
        val bottomKeep = 16.dp.toPx()
        val w = size.width - left
        val h = size.height - top - bottomKeep
        val maxV = (steps.lastOrNull() ?: 1L).coerceAtLeast(1L).toFloat()
        fun yOf(v: Float) = top + h - (v.coerceAtLeast(0f) / maxV) * h
        // grid: dashed lines with their values; a solid baseline
        stepLabels.forEach { (v, t) ->
            val y = yOf(v.toFloat())
            if (v == 0L) drawLine(grid, Offset(left, y), Offset(size.width, y), 1.dp.toPx())
            else drawLine(grid, Offset(left, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = dash)
            drawText(t, topLeft = Offset(0f, y - t.size.height / 2f))
        }
        if (cumulative.size < 2) return@Canvas
        // the first and last dates under the baseline
        firstLabel?.let { drawText(it, topLeft = Offset(left, top + h + 3.dp.toPx())) }
        lastLabel?.let { drawText(it, topLeft = Offset(size.width - it.size.width, top + h + 3.dp.toPx())) }
        val p = progress()
        val base = yOf(0f)
        val points = cumulative.mapIndexed { i, v -> Offset(left + w * i / (cumulative.size - 1), base + (yOf(v.toFloat()) - base) * p) }
        path.reset()
        path.moveTo(points.first().x, points.first().y)
        for (i in 1 until points.size) path.lineTo(points[i].x, points[i].y)
        fill.reset()
        fill.addPath(path)
        fill.lineTo(points.last().x, base)
        fill.lineTo(points.first().x, base)
        fill.close()
        drawPath(fill, Brush.verticalGradient(listOf(line.copy(alpha = 0.25f), line.copy(alpha = 0f)), startY = top, endY = base))
        drawPath(path, line, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        val dot = (if (points.size > 60) 1.5f else 3f).dp.toPx() / 2f * 2f
        points.forEach { drawCircle(line, dot / 2f, it) }
        drawCircle(line, 5.dp.toPx(), points.last(), style = Stroke(1.5.dp.toPx()))
        // touch: a line at the finger, a dot on the line, and a tooltip
        touch?.let { i ->
            val pt = points[i]
            drawLine(label.copy(alpha = 0.5f), Offset(pt.x, top), Offset(pt.x, base), 1.dp.toPx())
            drawCircle(line, 5.dp.toPx(), pt)
            val t = measurer.measure("${daily[i].first.format(shortDate)} · ${Money.format(cumulative[i])}", labelStyle.copy(color = cs.inverseOnSurface))
            val pad = 6.dp.toPx()
            val bw = t.size.width + pad * 2
            val bh = t.size.height + pad * 2
            val above = pt.y - 8.dp.toPx() - bh >= 0f
            val maxX = (size.width - bw).coerceAtLeast(0f)
            val minX = left.coerceAtMost(maxX)
            val bx = (pt.x - bw / 2).coerceIn(minX, maxX)
            val by = if (above) pt.y - 8.dp.toPx() - bh else pt.y + 8.dp.toPx()
            drawRoundRect(cs.inverseSurface, Offset(bx, by), androidx.compose.ui.geometry.Size(bw, bh), androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()))
            drawText(t, topLeft = Offset(bx + pad, by + pad))
        }
    }
}
