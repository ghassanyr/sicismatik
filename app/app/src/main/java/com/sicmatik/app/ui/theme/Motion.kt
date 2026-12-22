package com.sicmatik.app.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring

/** Every movement in the app uses one of these, so it all feels like the same material. */
object Motion {
    /** Things that land: podium columns, buttons popping back. */
    fun <T> bouncy(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.55f, stiffness = 260f)

    /** Things that travel: players swapping places, tabs, feed rows. */
    fun <T> glide(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 320f)

    /** Direct answers to a finger. */
    fun <T> snappy(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.7f, stiffness = 900f)

    /** Rolling digits and draining liquid, where a bounce would look wrong. */
    fun <T> smooth(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 180f)

    /** Overshoots a little before settling, for drawings that follow one shared clock. */
    fun pop(t: Float): Float {
        val u = t - 1f
        return 1f + 2.2f * u * u * u + 1.2f * u * u
    }

    const val HOLD_MILLIS = 480
}
