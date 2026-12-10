// The start screen's swipeable purchase row: right to refund, left to delete.
package com.jlees.mibudget.ui.purchases

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.only
import com.jlees.mibudget.ui.common.listReveal

import androidx.compose.ui.input.pointer.pointerInput

import com.jlees.mibudget.ui.common.Sym

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * A row that can be swiped: right to refund it ([canRefund]), left to delete it. It only takes the gesture when it's
 * clearly sideways (SwipeRules.SIDEWAYS: scrolling the list past it, even a little diagonally, never moves it), and acts
 * only far enough (30% of the row) or on a hard flick already 12% of the way (SwipeRules.acts), with a haptic tick as it
 * arms. Its colour fades in from 40% and its icon grows (SwipeRules). Letting go there refunds or deletes it at once (with Undo) and the
 * row springs back home; short of it, it springs back.
 */
@Composable
internal fun SwipeRow(
    canRefund: Boolean, enabled: Boolean, onRefund: () -> Unit, onDelete: () -> Unit, tick: () -> Unit,
    modifier: Modifier = Modifier, content: @Composable () -> Unit,
) {
    val rules = com.jlees.mibudget.ui.common.SwipeRules
    val reduced = com.jlees.mibudget.ui.common.LocalReducedMotion.current
    val tx = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var width by remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    var deleting by remember { androidx.compose.runtime.mutableStateOf(false) }
    val refund by androidx.compose.runtime.rememberUpdatedState(onRefund)
    val delete by androidx.compose.runtime.rememberUpdatedState(onDelete)
    val canRight by androidx.compose.runtime.rememberUpdatedState(canRefund)
    val curTick by androidx.compose.runtime.rememberUpdatedState(tick)
    val curReduced by androidx.compose.runtime.rememberUpdatedState(reduced)
    val progress = { tx.value / width }
    androidx.compose.runtime.LaunchedEffect(enabled) {
        if (!enabled && !deleting) tx.snapTo(0f)
    }
    // Pointer input lives on the stationary outer Box (not the translated child) so translating the row never feeds
    // back into local pointer coordinates or velocity tracking.
    Box(
        modifier.fillMaxWidth().onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .then(if (!enabled) Modifier else Modifier.pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (deleting) return@awaitEachGesture
                    // wait until it's clearly one way: sideways (and SIDEWAYS times more than up or down) takes it;
                    // up or down first leaves it to the list's scrolling
                    var total = androidx.compose.ui.geometry.Offset.Zero
                    var claimed = false
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                        if (!c.pressed || c.isConsumed || deleting) return@awaitEachGesture
                        total += c.positionChange()
                        val ax = kotlin.math.abs(total.x); val ay = kotlin.math.abs(total.y)
                        if (ay > slop && ay * rules.SIDEWAYS >= ax) return@awaitEachGesture
                        if (ax > slop && ax >= ay * rules.SIDEWAYS && (total.x < 0 || canRight)) { claimed = true; c.consume(); break }
                    }
                    if (!claimed || deleting) return@awaitEachGesture
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { tx.stop() }
                    val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    var armed = false
                    var pos = tx.value
                    horizontalDrag(down.id) { c ->
                        tracker.addPosition(c.uptimeMillis, c.position)
                        pos = (pos + c.positionChange().x).let { if (canRight) it else it.coerceAtMost(0f) }
                        val now = pos
                        scope.launch(start = CoroutineStart.UNDISPATCHED) { tx.snapTo(now) }
                        c.consume()
                        val armedNow = kotlin.math.abs(pos / width) >= rules.ARM_AT
                        if (armedNow != armed) { armed = armedNow; curTick() }
                    }
                    val speed = tracker.calculateVelocity().x / density // dp a second
                    val at = pos / width
                    val acts = rules.acts(at, speed)
                    if (acts && at < 0) {
                        // deleted: it slides off the way it was going (exit 200), then leaves the list
                        deleting = true
                        scope.launch {
                            try {
                                if (curReduced) tx.snapTo(-width)
                                else tx.animateTo(-width, com.jlees.mibudget.ui.common.Motion.exit(200))
                            } finally {
                                delete()
                            }
                        }
                    } else {
                        if (acts) refund()
                        // refunded (it stays in the list) or let go short: back home, keeping the fling's speed
                        scope.launch {
                            if (curReduced) tx.snapTo(0f)
                            else tx.animateTo(0f, com.jlees.mibudget.ui.common.Motion.spatial(), initialVelocity = speed * density)
                        }
                    }
                }
            }),
    ) {
        // what's behind: only the side being uncovered, in its action's colour, taking the row's shape. Which side (or
        // none) is all composition reads; how far is read while drawing, so a swipe doesn't rebuild the row every frame
        val side by androidx.compose.runtime.remember { androidx.compose.runtime.derivedStateOf { kotlin.math.sign(tx.value) } }
        if (side != 0f) {
            val refunding = side > 0
            val cs = MaterialTheme.colorScheme
            val bg = if (refunding) cs.primaryContainer else cs.errorContainer
            val ink = if (refunding) cs.onPrimaryContainer else cs.onErrorContainer
            Row(
                Modifier.matchParentSize().listReveal().graphicsLayer { alpha = rules.colorAlpha(kotlin.math.abs(progress())) }.background(bg).padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (refunding) Arrangement.Start else Arrangement.End,
            ) {
                Icon(if (refunding) Sym.Undo else Sym.Delete, null,
                    Modifier.graphicsLayer { val sc = rules.iconScale(kotlin.math.abs(progress())); scaleX = sc; scaleY = sc }, tint = ink)
            }
        }
        Box(
            Modifier.fillMaxWidth().graphicsLayer { translationX = tx.value }
                // screen readers can't swipe: the same actions, on the row
                .semantics {
                    customActions = listOfNotNull(
                        if (canRefund) androidx.compose.ui.semantics.CustomAccessibilityAction("Refund") { refund(); true } else null,
                        androidx.compose.ui.semantics.CustomAccessibilityAction("Delete") { delete(); true },
                    )
                },
        ) { content() }
    }
}
