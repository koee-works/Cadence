package com.example.ui.theme

import android.provider.Settings
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/**
 * How much the app moves. Matches the web and iOS apps:
 * - NONE: changes happen instantly.
 * - SNAPPY: quick, about 150–200 ms.
 * - GRACEFUL: softer, about 300–450 ms.
 * - AUTO: NONE when Android's "Remove animations" is on, otherwise SNAPPY.
 */
enum class AnimationStyle(val label: String) {
    AUTO("Auto"),
    NONE("None"),
    SNAPPY("Snappy"),
    GRACEFUL("Graceful"),
}

/** Motion values every animation in the app reads, so one setting changes them all. */
@Immutable
data class CadenceMotion(
    val enabled: Boolean,
    /** Small changes: colours, pressed states. */
    val shortMillis: Int,
    /** Expanding and collapsing, progress rings. */
    val mediumMillis: Int,
    /** Repeating emphasis, such as the alarm pulse (one half-cycle). */
    val pulseMillis: Int,
    val easing: CubicBezierEasing,
) {
    fun <T> short(): FiniteAnimationSpec<T> = if (enabled) tween(shortMillis, easing = easing) else snap()
    fun <T> medium(): FiniteAnimationSpec<T> = if (enabled) tween(mediumMillis, easing = easing) else snap()

    /** Use for AnimatedVisibility(enter = motion.expandIn()). */
    fun expandIn(): EnterTransition =
        if (enabled) expandVertically(medium()) + fadeIn(short()) else EnterTransition.None

    fun collapseOut(): ExitTransition =
        if (enabled) shrinkVertically(medium()) + fadeOut(short()) else ExitTransition.None

    companion object {
        // Material 3 "emphasized decelerate" for Snappy; a softer ease-out for Graceful.
        private val SnappyEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
        private val GracefulEasing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

        val None = CadenceMotion(false, 0, 0, 0, SnappyEasing)
        val Snappy = CadenceMotion(true, 150, 200, 700, SnappyEasing)
        val Graceful = CadenceMotion(true, 300, 450, 1100, GracefulEasing)

        fun of(style: AnimationStyle, systemAnimationsOff: Boolean): CadenceMotion = when (style) {
            AnimationStyle.NONE -> None
            AnimationStyle.SNAPPY -> Snappy
            AnimationStyle.GRACEFUL -> Graceful
            AnimationStyle.AUTO -> if (systemAnimationsOff) None else Snappy
        }
    }
}

val LocalCadenceMotion = staticCompositionLocalOf { CadenceMotion.Snappy }

/** True when Android's developer or accessibility setting has turned animations off. */
@Composable
internal fun rememberSystemAnimationsOff(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}
