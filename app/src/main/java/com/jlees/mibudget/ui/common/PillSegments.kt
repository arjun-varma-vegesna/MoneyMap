// The split Pill's buttons: each segment, and how they travel out of (and back into) the Pill they grew from.
package com.jlees.mibudget.ui.common

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.lerp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.jlees.mibudget.ui.theme.LocalUi

/**
 * The Pill's segments: connected buttons that are the whole Pill (nothing behind them), 3 apart, the outer ends as
 * round as the Pill and the inner corners small, as mi.'s connected button groups. The destructive one (always first:
 * the far left) in errorContainer showing only its symbol, the main one (always last: the far right) in primary, any
 * others between in secondaryContainer.
 *
 * They morph smoothly out of (and back into) the Pill they grew from: at [mProvider] 1 the segments tile [origin]
 * seamlessly with zero overlap or gap in [bar]'s colour; toward 0 each segment expands cleanly along a disjoint
 * straight-line trajectory in sub-pixel GPU coordinates (zero per-frame re-measurement or integer-pixel snapping) as
 * the 3dp gaps and individual colours emerge.
 */
@Composable
internal fun MorphSegments(segments: List<PillSegment>, w: Float, h: Float, origin: Rect?, mProvider: () -> Float, bar: Color) {
    val cs = MaterialTheme.colorScheme
    val mi = LocalUi.current
    val d = LocalDensity.current
    val reduced = LocalReducedMotion.current
    val outer = with(d) { pillRadius(mi.radius).toPx() }
    val inner = with(d) { 6.dp.toPx() }
    val gap = with(d) { 3.dp.toPx() }
    val dangerW = with(d) { 72.dp.toPx() }
    val danger = segments.firstOrNull { it.danger }
    val main = segments.lastOrNull { it.main }
    val middle = segments.filter { it !== danger && it !== main }
    // the ones between, by label, kept while one that's gone shrinks away
    val shown = remember { mutableStateMapOf<String, PillSegment>() }
    middle.forEach { shown[it.label] = it }
    // one that's there when the Pill first shows starts whole (it's part of the morph out of the origin Pill); one that
    // comes later (Refund, back from editing) grows in from nothing, and one that goes shrinks to nothing
    var first by remember { mutableStateOf(true) }
    SideEffect { first = false }
    val weights = shown.keys.toList().associateWith { label ->
        key(label) {
            val here = middle.any { it.label == label }
            val a = remember { Animatable(if (first) 1f else 0f) }
            androidx.compose.runtime.LaunchedEffect(here, reduced) {
                if (reduced) a.snapTo(if (here) 1f else 0f)
                else a.animateTo(if (here) 1f else 0f, Motion.noBounce()) // growing or shrinking, without overshoot
                if (!here) shown.remove(label)
            }
            a.value
        }
    }
    class Item(val slotKey: String, val s: PillSegment, val bg: Color, val ink: Color, val fixed: Float?, val weight: Float, val iconOnly: Boolean = false)
    val items = buildList {
        if (danger != null) add(Item("danger", danger, cs.errorContainer, cs.onErrorContainer, dangerW, 1f, iconOnly = true))
        shown.forEach { (label, s) -> val wt = weights[label] ?: 0f; if (wt > 0.01f) add(Item("mid:$label", s, cs.secondaryContainer, cs.onSecondaryContainer, null, wt)) }
        if (main != null) add(Item("main", main, cs.primary, cs.onPrimary, null, 1f))
    }
    if (items.isEmpty()) return
    // their places at rest: the fixed ones their width, the rest sharing what's left (a gap fades with the one going)
    val gaps = items.zipWithNext { a, b -> gap * minOf(a.weight, b.weight) }
    val flex = (w - items.sumOf { (it.fixed ?: 0f).toDouble() }.toFloat() - gaps.sum()).coerceAtLeast(0f)
    val totalWeight = items.filter { it.fixed == null }.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(0.001f)

    class LayoutItem(val item: Item, val rest: Rect, val originSlice: Rect?, val isFirst: Boolean, val isLast: Boolean)
    val widths = items.map { it.fixed ?: (flex * it.weight / totalWeight) }
    val sumWidths = widths.sum().coerceAtLeast(1f)
    // Partition `origin` into strictly disjoint slices so outer segments always stay at least as wide as the pill's
    // end-cap radius (preventing Skia from clamping their outer corner radii at m = 1) while tiling `origin` exactly.
    val originSlices: List<Rect?> = if (origin == null) {
        List(items.size) { null }
    } else if (items.size == 1) {
        listOf(origin)
    } else {
        val minEdge = minOf(origin.height / 2f, origin.width / items.size)
        val raw = widths.map { origin.width * (it / sumWidths) }.toMutableList()
        var extra = 0f
        for (edgeIdx in intArrayOf(0, items.lastIndex)) {
            if (raw[edgeIdx] < minEdge) {
                extra += minEdge - raw[edgeIdx]
                raw[edgeIdx] = minEdge
            }
        }
        if (extra > 0f) {
            val reducible = raw.indices.filter { raw[it] > minEdge }
            val slack = reducible.sumOf { (raw[it] - minEdge).toDouble() }.toFloat()
            if (slack > 0f) {
                val scale = (extra / slack).coerceAtMost(1f)
                reducible.forEach { raw[it] -= (raw[it] - minEdge) * scale }
            }
        }
        var ox = origin.left
        raw.mapIndexed { idx, sw ->
            val right = if (idx == raw.lastIndex) origin.right else ox + sw
            Rect(ox, origin.top, right, origin.bottom).also { ox = right }
        }
    }
    var x = 0f
    val laidOut = items.mapIndexed { i, it ->
        val segW = widths[i]
        val rest = Rect(x, 0f, x + segW, h)
        x += segW + (gaps.getOrNull(i) ?: 0f)
        LayoutItem(it, rest, originSlices[i], i == 0, i == items.lastIndex)
    }

    val morphing by remember(mProvider, origin) { derivedStateOf { origin != null && mProvider() > 0.001f } }
    val showText by remember(mProvider, origin) { derivedStateOf { origin == null || mProvider() < 0.55f } }
    val off = cs.surfaceContainerHighest
    val restTotal = remember(w, h) { Rect(0f, 0f, w, h) }
    val segPath = remember { Path() }

    // While morphing, paint all disjoint segment shapes in one sub-pixel GPU Canvas (zero per-frame re-measures or integer wobble).
    if (morphing && origin != null) {
        Canvas(Modifier.fillMaxSize()) {
            val curM = mProvider()
            // Near m = 1, back the touching 0px seams with the exact bar colour so sub-pixel AA never shows a hairline.
            val seamAlpha = ((curM - 0.72f) / 0.28f).coerceIn(0f, 1f)
            if (seamAlpha > 0f) {
                val outerRect = lerp(restTotal, origin, curM)
                val r = outerRect.height / 2f
                segPath.reset()
                segPath.addRoundRect(RoundRect(outerRect, CornerRadius(r, r)))
                drawPath(segPath, bar.copy(alpha = seamAlpha))
            }
            laidOut.forEach { li ->
                val slice = li.originSlice ?: return@forEach
                val cur = lerp(li.rest, slice, curM)
                val round = cur.height / 2f
                val st = if (li.isFirst) lerp(outer, round, curM) else inner * (1f - curM)
                val en = if (li.isLast) lerp(outer, round, curM) else inner * (1f - curM)
                val targetBg = if (li.item.s.enabled) li.item.bg else off
                val fill = androidx.compose.ui.graphics.lerp(targetBg, bar, curM)
                segPath.reset()
                segPath.addRoundRect(
                    RoundRect(
                        left = cur.left, top = cur.top, right = cur.right, bottom = cur.bottom,
                        topLeftCornerRadius = CornerRadius(st, st),
                        bottomLeftCornerRadius = CornerRadius(st, st),
                        topRightCornerRadius = CornerRadius(en, en),
                        bottomRightCornerRadius = CornerRadius(en, en),
                    )
                )
                drawPath(segPath, fill)
            }
        }
    }

    // Segments remain measured once at their resting geometry; during morphing their labels glide smoothly via GPU graphicsLayer.
    laidOut.forEach { li ->
        val restStart = if (li.isFirst) outer else inner
        val restEnd = if (li.isLast) outer else inner
        // Key by stable role slot so main-button label changes (Edit → Save Changes) stay in the same Segment and crossfade cleanly.
        key(li.item.slotKey) {
            Segment(
                s = li.item.s,
                rest = li.rest,
                originSlice = li.originSlice,
                restStart = restStart,
                restEnd = restEnd,
                restBg = li.item.bg,
                ink = li.item.ink,
                mProvider = mProvider,
                morphing = morphing,
                showText = showText,
                iconOnly = li.item.iconOnly,
                contentWidth = with(d) { li.rest.width.toDp() },
            )
        }
    }
}

@Composable
private fun Segment(
    s: PillSegment,
    rest: Rect,
    originSlice: Rect?,
    restStart: Float,
    restEnd: Float,
    restBg: Color,
    ink: Color,
    mProvider: () -> Float,
    morphing: Boolean,
    showText: Boolean,
    iconOnly: Boolean,
    contentWidth: androidx.compose.ui.unit.Dp,
) {
    val reduced = LocalReducedMotion.current
    // not ready yet (Add Purchase before there's an amount): solid grey with dimmer text, never see-through, easing
    // into its colours as it becomes ready
    val on = animateFloatAsState(if (s.enabled) 1f else 0f, if (reduced) snap() else tween(180), label = "enabled")
    val cs = MaterialTheme.colorScheme
    val off = cs.surfaceContainerHighest
    val restShape = remember(restStart, restEnd) {
        RoundedCornerShape(topStart = restStart, bottomStart = restStart, topEnd = restEnd, bottomEnd = restEnd)
    }
    val text = androidx.compose.ui.graphics.lerp(androidx.compose.ui.graphics.lerp(off, cs.onSurface, 0.45f), ink, on.value)
    Box(
        Modifier.placedAt { rest }
            .then(
                if (morphing) Modifier
                else Modifier
                    .clip(restShape)
                    .drawBehind { drawRect(androidx.compose.ui.graphics.lerp(off, restBg, on.value)) }
                    .clickable(enabled = s.enabled, role = Role.Button, onClickLabel = s.label, onClick = s.onClick),
            ),
        contentAlignment = Alignment.Center,
    ) {
        // What it says keeps its size and stays centred on the morphing segment via sub-pixel GPU translation, fading in cleanly.
        if (showText) Box(
            Modifier.requiredWidth(contentWidth).graphicsLayer {
                val curM = mProvider()
                if (originSlice != null && curM > 0f) {
                    val cur = lerp(rest, originSlice, curM)
                    translationX = cur.center.x - rest.center.x
                    translationY = cur.center.y - rest.center.y
                    alpha = ((0.55f - curM) / 0.55f).coerceIn(0f, 1f)
                } else {
                    translationX = 0f
                    translationY = 0f
                    alpha = 1f
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                s.label to s.icon,
                transitionSpec = {
                    if (reduced) EnterTransition.None togetherWith ExitTransition.None
                    else fadeIn(Motion.enter(180)) togetherWith fadeOut(Motion.exit(90))
                },
                label = "segment label",
            ) { (label, icon) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, if (iconOnly) label else null, Modifier.size(22.dp), tint = text)
                    if (!iconOnly) {
                        Spacer(Modifier.width(8.dp))
                        Text(label, color = text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
    }
}
