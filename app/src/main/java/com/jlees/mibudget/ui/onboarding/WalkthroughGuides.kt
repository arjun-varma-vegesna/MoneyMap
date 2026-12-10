// The walkthrough's practice screens: the pretend start screen, page, morphing Pill and field it teaches on, and the finger that shows each gesture.
package com.jlees.mibudget.ui.onboarding

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import com.jlees.mibudget.ui.common.LocalReducedMotion
import com.jlees.mibudget.ui.common.MainBarPillLook
import com.jlees.mibudget.ui.common.MiListRow
import com.jlees.mibudget.ui.common.Motion
import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.common.popScaleState
import com.jlees.mibudget.ui.settings.Item
import com.jlees.mibudget.ui.settings.segment
import com.jlees.mibudget.ui.theme.LocalUi
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** An edge button of the main bar, as it looks: a 26dp symbol on the background in a 52dp spot. */
@Composable
internal fun GuideEdge(icon: ImageVector, modifier: Modifier) {
    Box(modifier.size(52.dp), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onSurface) }
}

/** One sample purchase on the copy's start screen. */
private data class GuideBuy(val name: String, val cents: Long, val category: String, val icon: ImageVector)

/**
 * The copy's purchases, as the start screen's table rows. The first is the app's own swipe row ([SwipeRow]), so it
 * moves exactly as the real ones do: right refunds it (it shows as refunded), left deletes it (it slides away). A
 * deleted one comes back a moment later, so the other swipe can still be tried. Nothing real changes, and no notice
 * shows: the checklist ticking is the feedback.
 */
@Composable
internal fun GuidePurchases(onRow: (Rect) -> Unit, swipeable: Boolean, onRefunded: () -> Unit, onDeleted: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptics = com.jlees.mibudget.ui.common.LocalHaptics.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val rows = remember {
        listOf(
            GuideBuy("Corner Market", 4218, "Groceries", Sym.ShoppingCart),
            GuideBuy("Blue Bottle", 650, "Coffee & Snacks", Sym.LocalCafe),
            GuideBuy("Noodle Bar", 1875, "Restaurants", Sym.Restaurant),
        )
    }
    var refunded by remember { mutableStateOf(false) }
    var gone by remember { mutableStateOf(false) }
    var version by remember { androidx.compose.runtime.mutableIntStateOf(0) } // a fresh swipe row each time it comes back
    fun comeBack() { version++; gone = false }
    rows.forEachIndexed { i, b ->
        val row: @Composable () -> Unit = {
            val amount = com.jlees.mibudget.domain.Money.format(b.cents)
            val isRefunded = i == 0 && refunded
            MiListRow(
                title = b.name,
                // as the app's rows: the amount, crossed out with "Refunded" after it once refunded
                lead = androidx.compose.ui.text.buildAnnotatedString {
                    withStyle(androidx.compose.ui.text.SpanStyle(color = cs.primary,
                        textDecoration = if (isRefunded) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)) { append(amount) }
                    if (isRefunded) withStyle(androidx.compose.ui.text.SpanStyle(color = cs.primary)) { append("  Refunded") }
                },
                details = AnnotatedString(b.category), gap = false,
                leading = { Box(Modifier.size(44.dp).clip(CircleShape).background(cs.surfaceContainerHigh), contentAlignment = Alignment.Center) { Icon(b.icon, null, Modifier.size(22.dp), tint = cs.onSurfaceVariant) } },
                modifier = Modifier.background(with(LocalUi.current) { cs.homeBackground }),
            )
        }
        val reduced = LocalReducedMotion.current
        if (i == 0) androidx.compose.animation.AnimatedVisibility(
            !gone,
            enter = if (reduced) EnterTransition.None else androidx.compose.animation.expandVertically(Motion.enter(250)) + androidx.compose.animation.fadeIn(Motion.enter(200)),
            exit = if (reduced) ExitTransition.None else androidx.compose.animation.shrinkVertically(Motion.exit(200)) + androidx.compose.animation.fadeOut(Motion.exit(150)),
        ) {
            androidx.compose.runtime.key(version) {
                com.jlees.mibudget.ui.purchases.SwipeRow(
                    canRefund = !refunded, enabled = swipeable,
                    onRefund = { refunded = true; onRefunded() },
                    onDelete = {
                        gone = true; onDeleted()
                        // back a moment after, so the other swipe can still be tried
                        scope.launch { kotlinx.coroutines.delay(1_200); comeBack() }
                    },
                    tick = { haptics?.tick() },
                    modifier = Modifier.onGloballyPositioned { onRow(it.boundsInRoot()) },
                ) { row() }
            }
        } else row()
    }
}

/** A copy of the Library, Settings or the Calendar, [p] of the way in from its side, with its search Pill at the bottom. */
@Composable
internal fun GuidePage(page: Page, p: () -> Float, pillSwipe: Modifier) {
    val cs = MaterialTheme.colorScheme
    val mi = LocalUi.current
    Box(
        Modifier.fillMaxSize().zIndex(6f)
            .graphicsLayer {
                val cur = p()
                when (page.side) {
                    Side.LEFT -> translationX = -size.width * (1f - cur)
                    Side.RIGHT -> translationX = size.width * (1f - cur)
                    Side.UP -> translationY = size.height * (1f - cur)
                }
                shadowElevation = if (cur > 0.001f && cur < 0.999f) 8.dp.toPx() else 0f
            }
            .background(cs.surfaceContainerLow).clickable(interactionSource = null, indication = null) {}.windowInsetsPadding(WindowInsets.systemBars),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(page.title, Modifier.weight(1f), color = cs.onSurface, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Box(Modifier.size(48.dp).clip(CircleShape).background(cs.secondaryContainer), contentAlignment = Alignment.Center) { Icon(Sym.Close, null, tint = cs.onSecondaryContainer) }
            }
            when (page) {
                Page.LIBRARY -> Column(Modifier.padding(top = 16.dp, end = 12.dp)) {
                    listOf(Triple("Music Service", 1099L, "renews in 3 days"), Triple("Cloud Storage", 299L, "renews in 9 days"), Triple("Streaming", 1549L, "renews in 12 days"))
                        .forEach { (name, cents, due) ->
                            val price = com.jlees.mibudget.domain.Money.format(cents) + "/mo"
                            MiListRow(
                                title = name, lead = AnnotatedString(due), details = AnnotatedString(""), gap = false,
                                leading = { Box(Modifier.size(44.dp).clip(CircleShape).background(cs.surfaceContainerHigh), contentAlignment = Alignment.Center) { Icon(Sym.Autorenew, null, Modifier.size(22.dp), tint = cs.onSurfaceVariant) } },
                                trailing = { Text(price, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold) },
                            )
                        }
                }
                Page.SETTINGS -> Column(Modifier.padding(top = 16.dp, end = 12.dp)) {
                    // Settings' own rows, in their rounded block
                    listOf(Triple(Sym.Savings, "Budgeting", "How budgets, weeks and amounts work"), Triple(Sym.Palette, "Look & Feel", "Colors, UI and haptics"), Triple(Sym.Vibration, "Gestures", "How gestures work throughout Money Map"))
                        .forEachIndexed { i, (icon, title, sub) ->
                            Box(Modifier.segment(i, 3)) { Item(icon, title, sub, trailing = { Icon(Sym.ChevronRight, null, Modifier.size(22.dp), tint = cs.onSurfaceVariant) }) }
                        }
                }
                Page.CALENDAR -> Column(Modifier.padding(top = 16.dp, end = 12.dp)) {
                    Text("November", color = cs.onSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 12.dp))
                    // days shaded by spending, as the real calendar's
                    val shade = listOf(0, 2, 0, 1, 3, 0, 1, 2, 0, 0, 1, 3, 2, 0, 1, 0, 2, 1, 0, 3, 1, 0, 0, 2, 1, 0, 1, 2)
                    shade.chunked(7).forEachIndexed { w, week ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                            week.forEachIndexed { d, level ->
                                Box(
                                    Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                                        .background(if (level == 0) Color.Transparent else cs.primary.copy(alpha = 0.15f + 0.2f * level)),
                                    contentAlignment = Alignment.TopStart,
                                ) { Text("${w * 7 + d + 1}", Modifier.padding(6.dp), color = cs.onSurface, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                }
            }
        }
        // its search Pill, where the real one sits
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp).height(70.dp)
                .then(pillSwipe)
                .graphicsLayer { alpha = if (p() < 0.999f) 0f else 1f } // the morphing Pill stands in while it moves
                .shadow(10.dp, RoundedCornerShape(35.dp)).clip(RoundedCornerShape(35.dp)).background(with(mi) { cs.pillBar }).padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) { GuideField("Search") }
    }
}

/**
 * The Pill between the bar's and a page's, [m] of the way from the page's ([from], root px) to the bar's ([to]): its
 * place, size, colour and shadow travel, its search field fading out over the first half (keeping its width, centred)
 * and the bar's buttons fading in over the second (at their own size, centred), as the app's sheets do.
 */
@Composable
internal fun GuideMorph(from: Rect?, to: Rect?, m: () -> Float) {
    if (from == null || to == null) return
    val cs = MaterialTheme.colorScheme
    val mi = LocalUi.current
    val density = LocalDensity.current
    val pillBarColor = with(mi) { cs.pillBar }
    val barColor = cs.surfaceContainerHigh
    val showField by remember(m) { derivedStateOf { m() < 0.5f } }
    with(density) {
        Box(
            Modifier.zIndex(7f)
                .offset {
                    val r = androidx.compose.ui.geometry.lerp(from, to, m())
                    IntOffset(r.left.roundToInt(), r.top.roundToInt())
                }
                .layout { measurable, _ ->
                    val r = androidx.compose.ui.geometry.lerp(from, to, m())
                    val p = measurable.measure(Constraints.fixed(r.width.roundToInt().coerceAtLeast(1), r.height.roundToInt().coerceAtLeast(1)))
                    layout(p.width, p.height) { p.place(0, 0) }
                }
                .graphicsLayer {
                    shadowElevation = lerp(10f, 6f, m()).dp.toPx()
                    shape = CircleShape
                    clip = true
                }
                .drawBehind {
                    drawRect(androidx.compose.ui.graphics.lerp(pillBarColor, barColor, m()))
                },
            contentAlignment = Alignment.Center,
        ) {
            if (showField) Box(Modifier.requiredWidth((from.width - 20 * density.density).toDp()).graphicsLayer { alpha = (1f - m() * 2f).coerceIn(0f, 1f) }) { GuideField("Search") }
            else Box(Modifier.wrapContentSize(unbounded = true).graphicsLayer { alpha = ((m() - 0.5f) * 2f).coerceIn(0f, 1f) }) { MainBarPillLook(Sym.Add, Sym.CalendarMonth, Sym.MoreVert) }
        }
    }
}

/** The copies' search field: the Pill's lighter field with the search symbol and [text]. */
@Composable
internal fun GuideField(text: String, modifier: Modifier = Modifier.fillMaxWidth()) {
    val cs = MaterialTheme.colorScheme
    val mi = LocalUi.current
    Row(
        modifier.height(49.dp).background(with(mi) { cs.pillField }, RoundedCornerShape(minOf(mi.radius * 1.5f, 24.5f).dp)).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Sym.Search, null, Modifier.padding(end = 12.dp).size(24.dp), tint = cs.onSurfaceVariant)
        Text(text, color = cs.onSurfaceVariant, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * A translucent fingertip acting out [move] over [at], on a loop: a 30dp white circle at 60% with a 2dp primary ring
 * (1400ms a phase, linear). It holds still when Android's "Remove animations" is on.
 */
@Composable
internal fun FingerHint(move: Move, at: Rect) {
    val cs = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val t = if (!reduced) rememberInfiniteTransition(label = "hint").animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "t")
    else remember { mutableFloatStateOf(0.5f) }
    val density = LocalDensity.current
    val size = 30.dp
    Box(
        Modifier.zIndex(10f).graphicsLayer {
            val cur = t.value
            val half = size.toPx() / 2
            val dx = when (move) { Move.RIGHT -> 90f * cur; Move.LEFT -> -90f * cur; else -> 0f }
            val dy = when (move) { Move.UP -> -110f * cur; Move.DOWN -> 110f * cur; else -> 0f }
            translationX = at.center.x - half + dx * density.density
            translationY = at.center.y - half + dy * density.density
            val s = if (move == Move.HOLD) 1f - 0.2f * (if (cur < 0.7f) cur / 0.7f else 1f) else 1f
            scaleX = s; scaleY = s
            alpha = if (move == Move.HOLD) 0.7f else 0.8f * sin(PI * cur).toFloat()
        }.size(size).clip(CircleShape).background(Color.White.copy(alpha = 0.6f)).border(2.dp, cs.primary, CircleShape),
    )
}

/** One line of a step's checklist: an empty circle, then a check that pops once it's done. */
@Composable
internal fun Check(label: String, on: Boolean) {
    val cs = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val circle = animateColorAsState(if (on) cs.primary else Color.Transparent, if (reduced) snap() else Motion.enter(200), label = "check")
    val pop = popScaleState(on)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(22.dp).graphicsLayer { val sc = pop.value; scaleX = sc; scaleY = sc }.clip(CircleShape)
                .drawBehind { drawRect(circle.value) }.border(2.dp, if (on) cs.primary else cs.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (on) Icon(Sym.Check, null, Modifier.size(16.dp), tint = cs.onPrimary) }
        Text(label, Modifier.padding(start = 10.dp), color = if (on) cs.onSurface else cs.onSurfaceVariant, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}
