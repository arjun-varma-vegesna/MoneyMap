// mi.'s motion, haptics and small physical touches (copied from mi. Browser's ui/common until a shared mi-design
// library exists): springs and tweens with fixed roles, a press that sinks and springs back, a pop when something turns
// on, a shake when nothing matches. The more often something is used, the less it animates.
package com.jlees.mibudget.ui.common

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** The widest pages and panels get (dp): on tablets, foldables and in landscape they stay centred at this width. */
const val COMFORTABLE_WIDTH = 720
const val PILL_MAX_WIDTH = 600

/** True when Android's "Remove animations" (animator_duration_scale <= 0) is active. Provided once in MainActivity. */
val LocalReducedMotion = staticCompositionLocalOf { false }

private fun isReducedMotion(context: android.content.Context): Boolean = runCatching {
    android.provider.Settings.Global.getFloat(
        context.contentResolver,
        android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) <= 0f
}.getOrDefault(false)

/**
 * Observes Android's animator duration scale once at the activity root so individual list rows never run
 * synchronous ContentResolver IPC and changes take effect immediately on resume or settings update.
 */
@Composable
fun rememberSystemReducedMotion(): Boolean {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var reduced by remember(context) { mutableStateOf(isReducedMotion(context)) }
    DisposableEffect(context, lifecycle) {
        val resolver = context.contentResolver
        val uri = android.provider.Settings.Global.getUriFor(android.provider.Settings.Global.ANIMATOR_DURATION_SCALE)
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduced = isReducedMotion(context) }
        }
        runCatching { resolver.registerContentObserver(uri, false, observer) }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) reduced = isReducedMotion(context)
        }
        lifecycle.addObserver(lifecycleObserver)
        onDispose {
            runCatching { resolver.unregisterContentObserver(observer) }
            lifecycle.removeObserver(lifecycleObserver)
        }
    }
    return reduced
}

/** True when two window/root bounds agree within [eps] px, ignoring sub-pixel float jitter during animations. */
internal fun Rect?.nearlyEquals(other: Rect?, eps: Float = 0.5f): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    return abs(left - other.left) <= eps &&
        abs(top - other.top) <= eps &&
        abs(right - other.right) <= eps &&
        abs(bottom - other.bottom) <= eps
}

object Motion {
    /** Big full-screen moves that follow a finger (a sheet sliding out at the finger's speed): fast, no long tail. */
    val switcher = spring<Float>(dampingRatio = 0.9f, stiffness = 900f, visibilityThreshold = 0.0005f)
    /** [switcher]'s spring for any value (a page sliding in by offset). */
    fun <T> switching(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.9f, stiffness = 900f)

    fun <T> fastSpatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.6f, stiffness = 800f) // swaps, a sheet opening
    fun <T> spatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 380f)     // settling, resets
    fun <T> noBounce(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 600f)      // growing without overshoot
    fun <T> springBack(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.45f, stiffness = 500f) // a dragged control returning

    /** Something arriving: fast at first, settling gently (Material's emphasized decelerate). */
    fun <T> enter(ms: Int = 250): FiniteAnimationSpec<T> = tween(ms, easing = ENTER)
    /** Something leaving: gathers speed, and goes quicker than it came (emphasized accelerate). */
    fun <T> exit(ms: Int = 150): FiniteAnimationSpec<T> = tween(ms, easing = EXIT)
    val ENTER = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EXIT = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
}

/** Something showing up in place (a panel, a line of details): fades in and grows. */
fun appear(reducedMotion: Boolean = false): androidx.compose.animation.EnterTransition =
    if (reducedMotion) androidx.compose.animation.EnterTransition.None
    else androidx.compose.animation.fadeIn(Motion.enter(200)) + androidx.compose.animation.expandVertically(Motion.enter(220))

/** The opposite of [appear]: fades out and shrinks. */
fun disappear(reducedMotion: Boolean = false): androidx.compose.animation.ExitTransition =
    if (reducedMotion) androidx.compose.animation.ExitTransition.None
    else androidx.compose.animation.fadeOut(Motion.exit(140)) + androidx.compose.animation.shrinkVertically(Motion.exit(160))

/** Pressed, it sinks to 94% within 100ms; let go, it springs back. Put it first in the chain, with the click's [source]. */
fun Modifier.pressScale(source: InteractionSource): Modifier = composed {
    if (LocalReducedMotion.current) return@composed this
    val pressed by source.collectIsPressedAsState()
    val s = animateFloatAsState(
        if (pressed) 0.94f else 1f,
        if (pressed) tween(100) else spring(dampingRatio = 0.6f, stiffness = 700f),
        label = "press",
    )
    graphicsLayer { scaleX = s.value; scaleY = s.value }
}

/**
 * Something just turned [on]: it pops to 125% and settles. Not on first showing, nor turning off.
 * Returned as a [State] so callers read it inside `graphicsLayer` without per-frame recomposition.
 */
@Composable
fun popScaleState(on: Boolean): State<Float> {
    val reduced = LocalReducedMotion.current
    val scale = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(on, reduced) {
        if (reduced) {
            if (scale.value != 1f) scale.snapTo(1f)
        } else if (seen && on) {
            scale.animateTo(1.25f, tween(100))
            scale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 550f))
        } else if (scale.value != 1f) {
            scale.snapTo(1f)
        }
        seen = true
    }
    return scale.asState()
}

/** Something just turned [on]: it pops to 125% and settles. Not on first showing, nor turning off. */
@Composable
fun popScale(on: Boolean): Float = popScaleState(on).value

/** An expander's arrow: points down closed, turns (200ms) to point up [open]. */
@Composable
fun Chevron(open: Boolean, size: Float, color: androidx.compose.ui.graphics.Color) {
    val reduced = LocalReducedMotion.current
    val turn = animateFloatAsState(
        if (open) 180f else 0f,
        if (reduced) snap() else Motion.enter(200),
        label = "chevron",
    )
    androidx.compose.material3.Icon(Sym.KeyboardArrowDown, null, Modifier.size(size.dp).graphicsLayer { rotationZ = turn.value }, tint = color)
}

/** A sideways shake (dp offset) each time [wrong] turns true: three swings over 300ms, a "no" nod. */
@Composable
fun shakeOffset(wrong: Boolean): Float {
    val reduced = LocalReducedMotion.current
    val x = remember { Animatable(0f) }
    LaunchedEffect(wrong, reduced) {
        if (reduced || !wrong) {
            if (x.value != 0f) x.snapTo(0f)
        } else {
            try {
                x.snapTo(0f)
                x.animateTo(0f, keyframes { durationMillis = 300; -8f at 50; 8f at 100; -6f at 150; 6f at 200; -3f at 250 })
            } finally {
                withContext(NonCancellable) { if (x.value != 0f) x.snapTo(0f) }
            }
        }
    }
    return x.value
}

/**
 * A sideways shake (dp offset) each time [trigger] increments (> 0): shakes on every blocked gesture, not every other.
 * Returned as a [State] so callers read it inside `graphicsLayer` without recomposing the screen on every frame.
 */
@Composable
fun shakeOffsetState(trigger: Int): State<Float> {
    val reduced = LocalReducedMotion.current
    val x = remember { Animatable(0f) }
    LaunchedEffect(trigger, reduced) {
        if (reduced || trigger <= 0) {
            if (x.value != 0f) x.snapTo(0f)
        } else {
            try {
                x.snapTo(0f)
                x.animateTo(0f, keyframes { durationMillis = 300; -8f at 50; 8f at 100; -6f at 150; 6f at 200; -3f at 250 })
            } finally {
                withContext(NonCancellable) { if (x.value != 0f) x.snapTo(0f) }
            }
        }
    }
    return x.asState()
}

/** A sideways shake (dp offset) each time [trigger] increments (> 0): shakes on every blocked gesture, not every other. */
@Composable
fun shakeOffset(trigger: Int): Float = shakeOffsetState(trigger).value

/**
 * Haptic feedback at a gesture's decision points (a swipe passing the point where it acts, a long press opening
 * something). Off with Settings › Look & Feel › Gesture Haptics; Android's own touch-feedback setting applies too.
 */
class Haptics(private val view: View, private val enabled: () -> Boolean) {
    fun tick() = perform(if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK)
    fun longPress() = perform(HapticFeedbackConstants.LONG_PRESS)
    private fun perform(effect: Int) { if (enabled()) view.performHapticFeedback(effect) }
}

/** Provided by MainActivity; null in previews. */
val LocalHaptics = staticCompositionLocalOf<Haptics?> { null }
