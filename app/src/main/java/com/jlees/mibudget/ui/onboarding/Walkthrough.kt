// The gesture walkthrough, as mi. Notes' and mi. Browser's: a hands-on tour over a light copy of mi. Budget itself,
// everything where it really is: the start screen (this month, its purchases, the main bar at the bottom), and the
// Library, Settings and the Calendar sliding in from their sides with their search Pills, each Pill growing out of the
// bar's. It teaches only the gestures: the buttons explain themselves. Each step asks for the real gesture and the copy
// responds as the app does; a caption card says what to try, ticking it off as you do, and everything but what to try
// dims. Nothing real is touched: no purchases or settings change, except the flag that it was seen. Shows once to
// everyone (AppSettings.walkthroughDone), and again from Settings › About › Gesture Walkthrough.
package com.jlees.mibudget.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import com.jlees.mibudget.ui.common.COMFORTABLE_WIDTH
import com.jlees.mibudget.ui.common.LocalHaptics
import com.jlees.mibudget.ui.common.LocalReducedMotion
import com.jlees.mibudget.ui.common.LocalSettings
import com.jlees.mibudget.ui.common.MainBarPillLook
import com.jlees.mibudget.ui.common.Motion
import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.common.nearlyEquals
import com.jlees.mibudget.ui.common.panGesture
import com.jlees.mibudget.ui.theme.LocalUi
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** One thing a step asks you to try: a line in the caption's checklist. [leaves]: going back out of the step's page. */
private enum class Task(val label: String, val leaves: Boolean = false) {
    LEAVE_LIBRARY("Swipe the search Pill left to go back", leaves = true),
    LEAVE_SETTINGS("Swipe the search Pill right to go back", leaves = true),
    LEAVE_CALENDAR("Swipe the search Pill down to go back", leaves = true),
    REFUND("Swipe a purchase right to refund it"),
    DELETE("Swipe a purchase left to delete it"),
}

/** Where a page comes in from: the side of the button that opens it (the Calendar rises from the bar). */
internal enum class Side { LEFT, RIGHT, UP }

/** The pages the main bar's Pill opens. */
internal enum class Page(val title: String, val side: Side) { LIBRARY("Subscriptions", Side.LEFT), SETTINGS("Settings", Side.RIGHT), CALENDAR("Calendar", Side.UP) }

/** The tour. [inside]: the caption once the step's page is open. [chips]: what the step needs, ticked off as it's done. */
private enum class Step(val title: String, val text: String, val inside: String = "", val chips: List<Task> = emptyList(), val page: Page? = null) {
    LIBRARY("Your Library", "Swipe the Pill right for your Library.", "Subscriptions, budgets and tools live here.",
        listOf(Task.LEAVE_LIBRARY), Page.LIBRARY),
    SETTINGS("Settings", "Swipe the Pill left for Settings.", "Every setting is here. Inside a section, swipe its Pill right to go up a level.",
        listOf(Task.LEAVE_SETTINGS), Page.SETTINGS),
    CALENDAR("Calendar", "Swipe the Pill up for the calendar.", "Each day is shaded by what you spent.",
        listOf(Task.LEAVE_CALENDAR), Page.CALENDAR),
    SEARCH("Search", "Hold the Pill to search your purchases."),
    MONTHS("Another Month", "Swipe this month sideways to see the one before."),
    ROWS("Refund or Delete", "Swipe a purchase right to refund it, or left to delete it.", chips = listOf(Task.REFUND, Task.DELETE)),
    DONE("You're All Set", "That's every gesture. Enjoy Money Map."),
}

/** Which way the fingertip hint moves. */
internal enum class Move { HOLD, UP, DOWN, LEFT, RIGHT }

@Composable
fun Walkthrough(onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val mi = LocalUi.current
    val settings = LocalSettings.current
    val reduced = LocalReducedMotion.current
    val haptics = LocalHaptics.current
    val scope = rememberCoroutineScope()
    val px = LocalDensity.current.density
    val screenW = LocalConfiguration.current.screenWidthDp.toFloat()

    // gestures that are off in Settings › Gestures aren't taught
    val steps = remember(settings.longPressSearch, settings.swipeMonths) {
        Step.entries.filter { (it != Step.SEARCH || settings.longPressSearch) && (it != Step.MONTHS || settings.swipeMonths) }
    }
    var step by remember { mutableStateOf(steps.first()) }
    var stepDone by remember { mutableStateOf(false) }
    val lit = remember { mutableStateListOf<Task>() }
    fun advance() { val i = steps.indexOf(step); if (i < steps.lastIndex) { step = steps[i + 1]; stepDone = false; lit.clear() } }
    fun complete() {
        if (stepDone) return
        stepDone = true; haptics?.tick()
        val at = step
        scope.launch { delay(900); if (step == at) advance() }
    }
    fun light(t: Task) {
        if (t !in step.chips || t in lit) return
        lit += t; haptics?.tick()
        if (step.chips.all { it in lit }) complete()
    }
    BackHandler { onDone() }

    // ---- the copy's state
    val pageP = remember { Animatable(0f) }  // the step's page: 0 away … 1 in place
    val search = remember { Animatable(0f) } // the bar's Pill widening into the search field
    var earlier by remember { mutableStateOf(false) } // swiped to last month
    var pageOpened by remember { mutableStateOf(false) }
    val rects = remember { mutableStateMapOf<String, Rect>() }
    LaunchedEffect(step) { pageP.snapTo(0f); search.snapTo(0f); pageOpened = false }

    val pagePProvider = remember(pageP) { { pageP.value } }
    val morphMProvider = remember(pageP) { { 1f - pageP.value } }
    val page = step.page
    val showSearchField by remember { derivedStateOf { search.value >= 0.5f } }
    val pageOpen by remember(page) { derivedStateOf { page != null && pageP.value > 0f } }
    val showMorph by remember(page) { derivedStateOf { page != null && pageP.value > 0f && pageP.value < 0.999f } }
    val pagePastHalf by remember(page) { derivedStateOf { page != null && pageP.value > 0.5f } }
    val pageFull by remember { derivedStateOf { pageP.value >= 1f } }

    Box(
        Modifier.fillMaxSize().zIndex(1000f).background(with(mi) { cs.homeBackground })
            .clickable(interactionSource = null, indication = null) {}, // the real screen stays out of reach until the tour ends
    ) {
        // ---- the start screen, as the app lays it out: this month, then its purchases
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
            Column(
                Modifier.fillMaxWidth().onGloballyPositioned { val r = it.boundsInRoot(); if (!rects["month"].nearlyEquals(r)) rects["month"] = r }
                    .panGesture(enabled = step == Step.MONTHS, onMove = { _, _ -> }, onRelease = { x, y, _, _ ->
                        if (abs(x) > abs(y) && abs(x) > 28f) { earlier = !earlier; haptics?.tick(); complete() }
                    })
                    .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 12.dp),
            ) {
                Text(if (earlier) "October" else "November", color = cs.onSurface, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold)
                Text(com.jlees.mibudget.domain.Money.format(if (earlier) 151_204 else 124_830), Modifier.padding(top = 12.dp).align(Alignment.CenterHorizontally),
                    color = cs.onSurface, fontSize = 48.sp, fontWeight = FontWeight.SemiBold)
                Text("spent ${if (earlier) "in October" else "this month"} · ${if (earlier) 41 else 4} purchases", Modifier.align(Alignment.CenterHorizontally),
                    color = cs.onSurfaceVariant, fontSize = 14.sp)
            }
            Text("Today", Modifier.padding(horizontal = 20.dp, vertical = 10.dp), color = cs.onSurfaceVariant, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            GuidePurchases(onRow = { r -> if (!rects["row"].nearlyEquals(r)) rects["row"] = r }, swipeable = step == Step.ROWS, onRefunded = { light(Task.REFUND) }, onDeleted = { light(Task.DELETE) })
        }

        // ---- the main bar, where it always is: Library · ( calendar  +  ⋮ ) · Settings
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            // as in the app: the edge buttons go while a page comes over them, and while the Pill searches
            GuideEdge(Sym.LibraryBooks, Modifier.align(Alignment.CenterStart).graphicsLayer { alpha = (1f - search.value) * (1f - pageP.value) })
            GuideEdge(Sym.Settings, Modifier.align(Alignment.CenterEnd).graphicsLayer { alpha = (1f - search.value) * (1f - pageP.value) })
            Box(
                Modifier.onGloballyPositioned { if (search.value == 0f) { val r = it.boundsInRoot(); if (!rects["bar"].nearlyEquals(r)) rects["bar"] = r } }
                    // while a page's Pill (morphing out of it) stands in for it, the bar's own Pill hides
                    .graphicsLayer { alpha = if (pageP.value > 0.001f) 0f else 1f }
                    .pointerInput(step, reduced) {
                        detectTapGestures(onLongPress = {
                            if (step == Step.SEARCH) {
                                haptics?.longPress()
                                scope.launch {
                                    if (reduced) search.snapTo(1f) else search.animateTo(1f, Motion.noBounce())
                                    complete()
                                    delay(800)
                                    if (reduced) search.snapTo(0f) else search.animateTo(0f, Motion.exit(200))
                                }
                            }
                        })
                    }
                    .panGesture(
                        enabled = true,
                        onMove = { x, y -> step.page?.let { p -> val pull = pullOf(p.side, x, y, screenW); if (pull > 0f) scope.launch(start = CoroutineStart.UNDISPATCHED) { pageP.snapTo(pull.coerceIn(0f, 1f)) } } },
                        onRelease = { x, y, vx, vy ->
                            val p = step.page ?: return@panGesture
                            val pull = pullOf(p.side, x, y, screenW)
                            val toward = when (p.side) { Side.LEFT -> vx; Side.RIGHT -> -vx; Side.UP -> -vy } * px * 1000f // px/s
                            val go = pull > 0.2f || (toward > 700f && pull > 0.03f)
                            if (go) pageOpened = true
                            scope.launch {
                                if (reduced) pageP.snapTo(if (go) 1f else 0f)
                                else pageP.animateTo(if (go) 1f else 0f, Motion.switcher)
                            }
                        },
                    )
                    .shadow(6.dp, CircleShape).background(cs.surfaceContainerHigh, CircleShape)
                    .layout { measurable, c ->
                        val s = search.value
                        val placeable = if (s > 0f && c.hasBoundedWidth) {
                            val w = (c.maxWidth * lerp(0.5f, 1f, s)).toInt().coerceAtLeast(1)
                            measurable.measure(c.copy(minWidth = w, maxWidth = w))
                        } else measurable.measure(c)
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                // its buttons explain themselves: the tour is for gestures
                if (!showSearchField) Box(Modifier.graphicsLayer { alpha = (1f - search.value * 2f).coerceIn(0f, 1f) }) { MainBarPillLook(Sym.Add, Sym.CalendarMonth, Sym.MoreVert) }
                else Box(Modifier.fillMaxWidth().height(68.dp).padding(horizontal = 10.dp).graphicsLayer { alpha = ((search.value - 0.5f) * 2f).coerceIn(0f, 1f) }, contentAlignment = Alignment.Center) {
                    GuideField("Search purchases")
                }
            }
        }

        // ---- the step's page, coming in from its side with the finger
        if (page != null && pageOpen) GuidePage(
            page, p = pagePProvider,
            pillSwipe = Modifier.panGesture(
                enabled = true,
                onMove = { x, y -> val back = pullOf(page.side, -x, -y, screenW); scope.launch(start = CoroutineStart.UNDISPATCHED) { pageP.snapTo((1f - back).coerceIn(0f, 1f)) } },
                onRelease = { x, y, vx, vy ->
                    val back = pullOf(page.side, -x, -y, screenW)
                    val speed = when (page.side) { Side.LEFT -> -vx; Side.RIGHT -> vx; Side.UP -> vy } * px * 1000f
                    val goes = back > 0.25f || speed > 500f
                    scope.launch {
                        if (reduced) pageP.snapTo(if (goes) 0f else 1f)
                        else pageP.animateTo(if (goes) 0f else 1f, Motion.switcher)
                    }
                    if (goes) step.chips.firstOrNull { it.leaves }?.let(::light)
                },
            ),
        )

        // where a page's search Pill sits once it's in (measured here, never drawn): the morph runs between this and the
        // bar's Pill. The page's own Pill can't be used: it's measured while the page slides, so it moves with it
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.systemBars)
            .padding(start = 10.dp, end = 10.dp, bottom = 10.dp).height(70.dp).onGloballyPositioned { val r = it.boundsInRoot(); if (!rects["rest"].nearlyEquals(r)) rects["rest"] = r })
        // ---- one Pill, always: as a page comes in (or goes), its search Pill grows out of the bar's and back
        if (showMorph) GuideMorph(from = rects["rest"], to = rects["bar"], m = morphMProvider)

        // ---- dim everything but what to try
        val spot = when {
            stepDone || step == Step.DONE -> null
            step == Step.ROWS -> rects["row"]
            step == Step.MONTHS -> rects["month"]
            pageOpen -> null
            else -> rects["bar"]
        }
        val dim = animateFloatAsState(if (spot == null) 0f else 0.5f, if (reduced) snap() else Motion.enter(200), label = "dim")
        val showDim by remember { derivedStateOf { dim.value > 0.001f } }
        if (showDim) Canvas(Modifier.fillMaxSize().zIndex(8f).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            drawRect(Color.Black.copy(alpha = dim.value))
            spot?.let { r ->
                val pad = 8.dp.toPx()
                drawRoundRect(Color.Transparent, Offset(r.left - pad, r.top - pad), Size(r.width + pad * 2, r.height + pad * 2),
                    CornerRadius(minOf(r.height / 2 + pad, 28.dp.toPx())), blendMode = BlendMode.Clear)
            }
        }

        // ---- the fingertip, acting out what to do next
        if (!stepDone && step != Step.DONE) {
            val hint: Pair<Rect?, Move> = when (step) {
                Step.SEARCH -> rects["bar"] to Move.HOLD
                Step.MONTHS -> rects["month"] to Move.RIGHT
                Step.ROWS -> rects["row"] to if (Task.REFUND in lit) Move.LEFT else Move.RIGHT
                else -> when {
                    page == null -> null to Move.HOLD
                    !pageOpen -> rects["bar"] to when (page.side) { Side.LEFT -> Move.RIGHT; Side.RIGHT -> Move.LEFT; Side.UP -> Move.UP }
                    else -> rects["rest"] to when (page.side) { Side.LEFT -> Move.LEFT; Side.RIGHT -> Move.RIGHT; Side.UP -> Move.DOWN }
                }
            }
            hint.first?.let { FingerHint(hint.second, it) }
        }

        // ---- the caption: at the top, out of the Pill's way; while a page is open, or the step is about the screen's
        // middle, it moves down to sit above the Pill
        val low = pagePastHalf || step == Step.ROWS || step == Step.MONTHS || step == Step.DONE
        val bias by animateFloatAsState(if (low) 1f else -1f, if (reduced) snap() else spring(0.85f, 300f), label = "caption")
        Box(Modifier.fillMaxSize().zIndex(9f).windowInsetsPadding(WindowInsets.systemBars).padding(top = 8.dp, bottom = 96.dp)) {
            Column(
                Modifier.align(BiasAlignment(0f, bias)).padding(horizontal = 16.dp).widthIn(max = COMFORTABLE_WIDTH.dp).fillMaxWidth()
                    .shadow(8.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerHigh).padding(20.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        steps.forEach { s -> Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (steps.indexOf(s) <= steps.indexOf(step)) cs.primary else cs.outlineVariant)) }
                    }
                    if (step != Step.DONE) TextButton(onClick = onDone, Modifier.padding(start = 8.dp)) { Text("Skip", color = cs.primary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                }
                Text(step.title, Modifier.padding(top = 8.dp), color = cs.onSurface, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Text(if (pageFull && step.inside.isNotEmpty()) step.inside else step.text, Modifier.padding(top = 4.dp),
                    color = cs.onSurfaceVariant, fontSize = 15.sp, lineHeight = 22.sp)
                // a page's checklist shows once it's open
                val shown = if (page == null) step.chips else if (!pageOpened) emptyList() else step.chips
                if (shown.isNotEmpty()) Column(Modifier.padding(top = 12.dp).animateContentSize(animationSpec = if (reduced) snap() else Motion.noBounce()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    shown.forEach { Check(it.label, it in lit) }
                }
                if (step == Step.DONE) Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) {
                    Button(onClick = onDone) { Text("Start Budgeting", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                } else Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AnimatedVisibility(
                        stepDone,
                        enter = if (reduced) EnterTransition.None else scaleIn(spring(0.5f, 500f), initialScale = 0.5f) + fadeIn(Motion.enter(150)),
                        exit = if (reduced) ExitTransition.None else fadeOut(Motion.exit(100)),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Sym.Check, null, Modifier.padding(end = 6.dp).size(20.dp), tint = cs.primary)
                            Text("Nice!", color = cs.primary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    // skipping a step leaves the copy where that step would have
                    TextButton(onClick = { scope.launch { pageP.snapTo(0f); advance() } }) {
                        Text("Next", color = cs.onSurfaceVariant, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** How far (0…1) a drag of [x], [y] dp has pulled a page in from [side]: a screen width sideways, 220dp up. */
private fun pullOf(side: Side, x: Float, y: Float, screenW: Float) = when (side) { Side.LEFT -> x / screenW; Side.RIGHT -> -x / screenW; Side.UP -> -y / 220f }
