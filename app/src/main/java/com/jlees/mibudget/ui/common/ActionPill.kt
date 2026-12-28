// The split action Pill: on one purchase's or subscription's page (its summary, and its editor) the bottom Pill holds
// that page's actions (Edit | Refund | Delete, or Delete | Save), as one Pill split into connected segments. It's the
// same Pill as everywhere ("One Pill, always morphing"): opening the page from a list, the list page's Pill (the main
// bar's, or a sheet's search Pill) turns into this one, its place, size, colour and contents travelling with the move;
// going back, it turns back. Swiping it right goes back, as every page's Pill does.
//
// It's drawn above all screens (ActionPillHost, in AppNav), so the move doesn't slide with either page. Screens declare
// theirs with ActionPill(spec); whoever opens such a page says where its Pill grows from (ActionPills.origin).
package com.jlees.mibudget.ui.common

import androidx.compose.ui.geometry.lerp
import androidx.activity.BackEventCompat
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.jlees.mibudget.ui.theme.LocalUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** One segment of the split Pill. [main]: the page's main action (primary); [danger]: destructive (errorContainer, its symbol only). */
class PillSegment(
    val label: String, val icon: ImageVector, val main: Boolean = false, val danger: Boolean = false,
    val enabled: Boolean = true, val onClick: () -> Unit,
)

/**
 * A page's split Pill: its segments, and where swiping it right goes (back). [backPops]: going back leaves the page
 * (it slides away with the finger, the Pill shrinking back into the one it came from), rather than staying on it
 * (out of editing: the Pill just follows the finger and springs back).
 */
class ActionPillSpec(val segments: List<PillSegment>, val onBack: () -> Unit, val backPops: Boolean = true)

/** Which Pill a page's split Pill grows out of (that one hides while this stands in for it). */
enum class PillOrigin { NONE, BAR, SHEET }

@Stable
class ActionPills(private val scope: CoroutineScope) {
    var spec by mutableStateOf<ActionPillSpec?>(null)
        private set
    /** Where the next page's Pill grows from (window px), set by whoever opens it; null: it's just there. */
    var origin by mutableStateOf<Rect?>(null)
        private set
    var originKind by mutableStateOf(PillOrigin.NONE)
        private set
    /**
     * Where the split Pill rests (window px), remembered between pages, so it can start morphing on its first frame.
     * Until it's known (the very first page), the Pill it grows from stays on screen: never a frame without a Pill.
     */
    internal var rest by mutableStateOf<Rect?>(null)
    /** The host has composed the split Pill: only from then does the Pill it grew from hide (never a frame with neither). */
    internal var drawn by mutableStateOf(false)
    /** 0: the split Pill at rest … 1: back at [origin], as the Pill it grew out of. */
    val m = Animatable(0f)
    private var owner: Any? = null
    /** What the sheet's search field it grew from shows (and whether that's a typed query rather than the placeholder). */
    internal var originText = "Search" to false
        private set
    /** A page is opening from a Pill and hasn't said what its own holds yet: until it does, the origin Pill's look stands in. */
    internal var pending by mutableStateOf(false)
        private set
    /** Updated from [LocalReducedMotion] so morphs skip cleanly when system animations are disabled. */
    var reducedMotion = false
    private var animJob: Job? = null

    /** A page is about to open from a Pill at [rect] ([kind]) (or from somewhere without one: null). */
    fun openFrom(rect: Rect?, kind: PillOrigin, text: Pair<String, Boolean> = "Search" to false) {
        animJob?.cancel()
        animJob = null
        if (reducedMotion || rect == null) {
            originText = text; origin = null; originKind = PillOrigin.NONE; pending = false
            scope.launch(start = CoroutineStart.UNDISPATCHED) { m.snapTo(0f) }
            return
        }
        originText = text; origin = rect; originKind = kind
        pending = owner == null
        if (pending) scope.launch(start = CoroutineStart.UNDISPATCHED) { m.snapTo(1f) }
    }

    /** The Pill the opener showed is hidden while this one stands in for it. */
    fun covers(kind: PillOrigin) = drawn && originKind == kind

    internal fun show(key: Any, s: ActionPillSpec) {
        if (owner === key) { spec = s; return }
        owner = key; spec = s; pending = false
        animJob?.cancel()
        animJob = scope.launch {
            if (!reducedMotion && origin != null) {
                m.snapTo(1f)
                // Let the newly pushed screen finish its initial composition at m = 1 before starting the morph clock.
                withFrameNanos { }
                m.animateTo(0f, MORPH_IN)
            } else m.snapTo(0f)
        }
    }

    internal fun update(key: Any, s: ActionPillSpec) { if (owner === key) spec = s }

    /** A finger is driving the back animation: page transitions go linearly, so the page stays under the finger. */
    var seeking = false
        internal set

    /** A back swipe let go short of going back: the Pill settles where it was. */
    internal fun settle() {
        if (owner != null) {
            animJob?.cancel()
            animJob = scope.launch {
                if (reducedMotion) m.snapTo(0f) else m.animateTo(0f, Motion.switcher)
            }
        }
    }
    internal fun drag(p: Float) {
        if (origin != null) {
            animJob?.cancel()
            animJob = null
            scope.launch(start = CoroutineStart.UNDISPATCHED) { m.snapTo(p) }
        }
    }

    /** The page is going back (or away): the Pill turns back into the one it came from, then the opener's shows again. */
    fun leave() {
        if (pending && owner == null) { pending = false; origin = null; originKind = PillOrigin.NONE; return }
        if (spec == null || owner == null) return
        owner = null
        animJob?.cancel()
        if (reducedMotion || origin == null) {
            spec = null; origin = null; originKind = PillOrigin.NONE
            scope.launch(start = CoroutineStart.UNDISPATCHED) { m.snapTo(0f) }
            return
        }
        animJob = scope.launch {
            m.animateTo(1f, MORPH_OUT)
            if (owner == null) { spec = null; origin = null; originKind = PillOrigin.NONE }
        }
    }

    internal fun release(key: Any) { if (owner === key) leave() }
}

val LocalActionPills = staticCompositionLocalOf<ActionPills?> { null }

/** This page's bottom Pill is the split action Pill [spec] (kept up to date as the page changes, e.g. into editing). */
@Composable
fun ActionPill(spec: ActionPillSpec) {
    val host = LocalActionPills.current ?: return
    val key = remember { Any() }
    DisposableEffect(key) {
        host.show(key, spec)
        onDispose { host.release(key) }
    }
    SideEffect { host.update(key, spec) }
}

/**
 * Draws the split Pill above every screen: at rest at the bottom (10 in from the sides and above the navigation bar,
 * riding on the keyboard while typing, up to 600 wide), or [ActionPills.m] of the way back to the Pill it grew from.
 * While it travels it's fully round, its colour and shadow go from the Pill's to the bar's, and its segments fade out
 * over the first half (keeping their width, centred) as the origin Pill's contents fade in over the second.
 */
@Composable
fun BoxScope.ActionPillHost(h: ActionPills, barContent: @Composable () -> Unit) {
    val reduced = LocalReducedMotion.current
    val spec = h.spec
    // set as this frame is applied, so the opener's Pill hides in the very frame this one first draws
    val drawing = (spec != null || h.pending) && h.rest != null
    SideEffect { h.reducedMotion = reduced; h.drawn = drawing }
    if (spec == null && !h.pending) return
    val cs = MaterialTheme.colorScheme
    val mi = LocalUi.current
    val density = LocalDensity.current
    val haptics = LocalHaptics.current
    val back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val screenW = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat()
    var progress by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var startedBack by remember { mutableStateOf(false) }
    var decided by remember { mutableStateOf(false) }
    var skipBack by remember { mutableStateOf(false) }
    // where it rests, measured and remembered for the next page. The swipe is read here, on this slot that stays
    // still, not on the Pill drawn inside it, which moves as it morphs (its own movement would feed back into the drag)
    Box(
        // it stays at the bottom while typing (it doesn't ride the keyboard)
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 10.dp, end = 10.dp, bottom = 10.dp).widthIn(max = PILL_MAX_WIDTH.dp).fillMaxWidth().height(70.dp)
            .onGloballyPositioned { val b = it.boundsInWindow(); if (!h.rest.nearlyEquals(b)) h.rest = b }
            // swiping it right goes back with the finger, as a sheet's Pill does: the page slides away under it (the
            // system's back animation, driven by the finger) as the Pill shrinks back toward the one it came from.
            // Past a quarter of the screen (or flung) letting go goes back; short of that everything settles.
            // (Read h.spec here, not spec: these lambdas live as long as the gesture does.)
            .panGesture(
                enabled = spec != null,
                onStart = {
                    progress = 0f
                    startedBack = false
                    decided = false
                    skipBack = false
                },
                onMove = { x, y ->
                    if (!decided) { decided = true; skipBack = x <= 0f || abs(y) > abs(x) }
                    if (skipBack) return@panGesture
                    if (!startedBack) {
                        startedBack = true
                        h.seeking = true
                        back?.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
                    }
                    val p = (x / screenW).coerceIn(0f, 1f)
                    if ((p > 0.25f) != (progress > 0.25f)) haptics?.tick() // past here, letting go goes back
                    progress = p
                    back?.dispatchOnBackProgressed(BackEventCompat(x * density.density, 0f, p, BackEventCompat.EDGE_LEFT))
                    // leaving the page: the Pill shrinks back toward the one it came from as the page slides
                    if (h.spec?.backPops == true) h.drag(p)
                },
                onRelease = { _, _, vx, _ ->
                    if (!startedBack) { progress = 0f; return@panGesture }
                    val go = progress > 0.25f || (vx > 0.5f && progress > 0.02f)
                    progress = 0f
                    startedBack = false
                    if (back == null) { if (go) h.spec?.onBack?.invoke() }
                    else if (go) back.onBackPressed() else { back.dispatchOnBackCancelled(); h.settle() }
                    h.seeking = false
                },
            ),
    ) {
        val r = h.rest ?: return@Box
        val from = h.origin
        val toBar = h.originKind == PillOrigin.BAR
        val bar = if (toBar) cs.surfaceContainerHigh else with(mi) { cs.pillBar }
        val restRel = remember(r) { Rect(0f, 0f, r.width, r.height) }
        val fromRel = remember(from, r) { from?.let { Rect(it.left - r.left, it.top - r.top, it.right - r.left, it.bottom - r.top) } }
        val mProvider = remember(h) { { h.m.value.coerceIn(0f, 1f) } }
        val atRel = remember(restRel, fromRel, mProvider) {
            {
                val curM = mProvider()
                if (fromRel != null && curM > 0f) lerp(restRel, fromRel, curM) else restRel
            }
        }
        val showShadow by remember(h) { derivedStateOf { h.m.value > 0.25f } }
        val showBack by remember(h) { derivedStateOf { h.m.value > 0.5f } }
        // Smooth shadow fade over m = 1 -> 0.25 (zero cliff at 0.5, gone before 3dp segment gaps widen and zero layout passes in the settling tail), plus pending pill backdrop.
        if (showShadow || spec == null) Box(
            Modifier.placedAt(atRel)
                .graphicsLayer {
                    val curM = mProvider()
                    val t = ((curM - 0.25f) / 0.75f).coerceIn(0f, 1f)
                    shadowElevation = lerp(0f, if (toBar) 6f else 10f, t).dp.toPx()
                    shape = CircleShape
                    clip = spec == null
                }
                .then(if (spec == null) Modifier.background(bar) else Modifier),
        )
        if (spec != null) MorphSegments(spec.segments, r.width, r.height, fromRel, mProvider, bar)
        if (showBack) Box(
            Modifier.fillMaxSize().graphicsLayer {
                val cur = atRel()
                translationX = cur.center.x - restRel.center.x
                translationY = cur.center.y - restRel.center.y
                alpha = ((mProvider() - 0.5f) * 2f).coerceIn(0f, 1f)
            },
            contentAlignment = Alignment.Center,
        ) {
            if (toBar) Box(Modifier.wrapContentSize(unbounded = true)) { barContent() }
            else Box(Modifier.requiredWidth(with(density) { (from?.width ?: r.width).toDp() - 20.dp })) { SearchFieldLook(h.originText) }
        }
    }
}

/** Lays this out exactly at [rect] (px, in its parent's coordinates), reading [rect] in layout/placement phase only. */
// (its size is reported within the parent's, so a segment at rest, inside its slot, is touchable all over)
internal fun Modifier.placedAt(rect: () -> Rect): Modifier = offset {
    val r = rect()
    IntOffset(r.left.roundToInt(), r.top.roundToInt())
}.layout { measurable, c ->
    val r = rect()
    val p = measurable.measure(Constraints.fixed(r.width.roundToInt().coerceAtLeast(0), r.height.roundToInt().coerceAtLeast(0)))
    layout(c.constrainWidth(p.width), c.constrainHeight(p.height)) { p.place(0, 0) }
}

/** A sheet's search field as it looks (for the split Pill to fade into as it shrinks back into a sheet's Pill). */
@Composable
private fun SearchFieldLook(text: Pair<String, Boolean>) {
    val cs = MaterialTheme.colorScheme
    val mi = LocalUi.current
    Row(
        Modifier.fillMaxWidth().height(49.dp).background(with(mi) { cs.pillField }, RoundedCornerShape(minOf(mi.radius * 1.5f, 24.5f).dp)).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Sym.Search, null, Modifier.padding(end = 12.dp).size(24.dp), tint = cs.onSurfaceVariant)
        Text(text.first, color = if (text.second) cs.onSurface else cs.onSurfaceVariant, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * One item's summary and its editor, as two pages: opening the editor slides it in over the summary from the right
 * (as a page opening); Back, whether the system gesture or the split Pill's swipe, slides it away with the finger,
 * showing the summary under it, and saving slides it out the same way. A new item ([canLeave] false) has only the
 * editor: Back leaves the whole page.
 */
@Composable
fun EditorPages(editing: Boolean, canLeave: Boolean, onLeave: () -> Unit, summary: @Composable () -> Unit, editor: @Composable () -> Unit) {
    val reduced = LocalReducedMotion.current
    // 0: the editor in place … 1: slid off to the right
    val p = remember { Animatable(if (editing) 0f else 1f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val leave by androidx.compose.runtime.rememberUpdatedState(onLeave)
    androidx.compose.runtime.LaunchedEffect(editing, reduced) {
        if (reduced) {
            p.snapTo(if (editing) 0f else 1f)
        } else if (!editing) {
            p.animateTo(1f, Motion.enter(240))
        } else if (canLeave && p.value > 0f) {
            // Let the heavy editor form finish its initial composition offscreen before starting the slide.
            if (p.value >= 0.999f) withFrameNanos { }
            p.animateTo(0f, Motion.switcher)
        }
    }
    androidx.activity.compose.PredictiveBackHandler(enabled = editing && canLeave) { events ->
        try {
            events.collect { p.snapTo(it.progress) }
            leave() // the rest of the way out follows (editing turns false)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            scope.launch { if (reduced) p.snapTo(0f) else p.animateTo(0f, Motion.switcher) }
            throw e
        }
    }
    val showSummary by remember(editing) { derivedStateOf { !editing || p.value > 0f } }
    val showEditor by remember(editing) { derivedStateOf { editing || p.value < 1f } }
    Box(Modifier.fillMaxSize()) {
        // under the editor, dimmed a little until it's uncovered (as a page under one sliding away)
        if (showSummary) Box(Modifier.fillMaxSize().graphicsLayer { alpha = lerp(0.6f, 1f, p.value) }) { summary() }
        if (showEditor) Box(Modifier.fillMaxSize().graphicsLayer { translationX = p.value * size.width }) { editor() }
    }
}

// Synchronized with NavHost's push (300ms) and pop (240ms) transitions so the Pill settles smoothly with the screen.
private val MORPH_IN = Motion.enter<Float>(300)
private val MORPH_OUT = Motion.enter<Float>(240)
