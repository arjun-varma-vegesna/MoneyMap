// The split Pill's buttons: each segment, and how they travel out of (and back into) the Pill they grew from.
package com.jlees.mibudget.ui.common

import androidx.compose.ui.geometry.lerp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.jlees.mibudget.ui.theme.LocalMi

/**
 * The Pill's segments: connected buttons that are the whole Pill (nothing behind them), 3 apart, the outer ends as
 * round as the Pill and the inner corners small, as mi.'s connected button groups. The destructive one (always first:
 * the far left) in errorContainer showing only its symbol, the main one (always last: the far right) in primary, any
 * others between in secondaryContainer.
 *
 * They morph out of the Pill they grew from: at [m] 1 every segment is that Pill (its place, its round shape, its
 * colour [bar]), all on top of each other; toward 0 each one travels to its own place, its corners and colour
 * becoming its own, so the Pill visibly splits into its buttons (and going back, they merge into it again). What
 * they say fades over the first half, staying centred. When the set changes (into editing and back) they also morph
 * in place, without springs: one that goes shrinks away, one that comes grows in, and the main one's label crossfades.
 */
@Composable
internal fun MorphSegments(segments: List<PillSegment>, w: Float, h: Float, origin: Rect?, m: Float, bar: Color) {
    val cs = MaterialTheme.colorScheme
    val mi = LocalMi.current
    val d = LocalDensity.current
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
    var first by remember { androidx.compose.runtime.mutableStateOf(true) }
    androidx.compose.runtime.SideEffect { first = false }
    val weights = shown.keys.toList().associateWith { label ->
        key(label) {
            val here = middle.any { it.label == label }
            val a = remember { Animatable(if (first) 1f else 0f) }
            androidx.compose.runtime.LaunchedEffect(here) {
                a.animateTo(if (here) 1f else 0f, tween(280, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                if (!here) shown.remove(label)
            }
            a.value
        }
    }
    class Item(val s: PillSegment, val bg: Color, val ink: Color, val fixed: Float?, val weight: Float, val iconOnly: Boolean = false)
    val items = buildList {
        if (danger != null) add(Item(danger, cs.errorContainer, cs.onErrorContainer, dangerW, 1f, iconOnly = true))
        shown.forEach { (label, s) -> val wt = weights[label] ?: 0f; if (wt > 0.01f) add(Item(s, cs.secondaryContainer, cs.onSecondaryContainer, null, wt)) }
        if (main != null) add(Item(main, cs.primary, cs.onPrimary, null, 1f))
    }
    if (items.isEmpty()) return
    // their places at rest: the fixed ones their width, the rest sharing what's left (a gap fades with the one going)
    val gaps = items.zipWithNext { a, b -> gap * minOf(a.weight, b.weight) }
    val flex = (w - items.sumOf { (it.fixed ?: 0f).toDouble() }.toFloat() - gaps.sum()).coerceAtLeast(0f)
    val totalWeight = items.filter { it.fixed == null }.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(0.001f)
    var x = 0f
    val textAlpha = (1f - m * 2f).coerceIn(0f, 1f)
    items.forEachIndexed { i, it ->
        val width = it.fixed ?: (flex * it.weight / totalWeight)
        val rest = Rect(x, 0f, x + width, h)
        x += width + (gaps.getOrNull(i) ?: 0f)
        val at = if (origin != null && m > 0f) lerp(rest, origin, m) else rest
        // its corners: its own at rest (the Corners setting), fully round at the other end, as Pills are while morphing
        val round = at.height / 2f
        val start = lerp(if (i == 0) outer else inner, round, m)
        val end = lerp(if (i == items.lastIndex) outer else inner, round, m)
        androidx.compose.runtime.key(it.s.label, it.fixed) {
            Segment(
                it.s, RoundedCornerShape(topStart = start, bottomStart = start, topEnd = end, bottomEnd = end),
                Modifier.placedAt(at), androidx.compose.ui.graphics.lerp(it.bg, bar, m), it.ink, textAlpha, clickable = m == 0f, iconOnly = it.iconOnly,
                contentWidth = with(d) { width.toDp() },
            )
        }
    }
}

@Composable
private fun Segment(
    s: PillSegment, shape: Shape, modifier: Modifier, bg: Color, ink: Color, textAlpha: Float, clickable: Boolean,
    iconOnly: Boolean, contentWidth: androidx.compose.ui.unit.Dp,
) {
    // not ready yet (Add Purchase before there's an amount): solid grey with dimmer text, never see-through, easing
    // into its colours as it becomes ready
    val on by animateFloatAsState(if (s.enabled) 1f else 0f, tween(180), label = "enabled")
    val cs = MaterialTheme.colorScheme
    val off = cs.surfaceContainerHighest
    val fill = androidx.compose.ui.graphics.lerp(off, bg, on)
    val text = androidx.compose.ui.graphics.lerp(androidx.compose.ui.graphics.lerp(off, cs.onSurface, 0.45f), ink, on)
    Box(
        modifier.clip(shape).background(fill)
            .clickable(enabled = s.enabled && clickable, role = Role.Button, onClickLabel = s.label, onClick = s.onClick),
        contentAlignment = Alignment.Center,
    ) {
        // what it says keeps its size and stays centred as the segment changes shape, and only fades; it crossfades
        // when it changes (Edit → Save Changes), without moving
        if (textAlpha > 0f) Box(Modifier.requiredWidth(contentWidth).graphicsLayer { alpha = textAlpha }, contentAlignment = Alignment.Center) {
            AnimatedContent(
                s.label to s.icon,
                transitionSpec = { fadeIn(Motion.enter(180)) togetherWith fadeOut(Motion.exit(90)) },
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
