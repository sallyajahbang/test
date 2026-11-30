package com.sally.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlin.math.abs

object NativeSpring {
    init {
        System.loadLibrary("sallyspring")
    }

    @JvmStatic
    external fun step(
        state: FloatArray,
        target: Float,
        stiffness: Float,
        damping: Float,
        dt: Float
    )
}

/**
 * Nilai animasi berbasis spring (dihitung di C++).
 */
class SpringValue(initial: Float) {
    private val state = floatArrayOf(initial, 0f)

    var value by mutableFloatStateOf(initial)
        private set

    fun snapTo(v: Float) {
        state[0] = v
        state[1] = 0f
        value = v
    }

    suspend fun animateTo(
        target: Float,
        initialVelocity: Float? = null,
        stiffness: Float = STIFFNESS,
        damping: Float = DAMPING
    ) {
        initialVelocity?.let { state[1] = it }

        var last = -1L
        while (true) {
            val now = withFrameNanos { it }
            if (last >= 0L) {
                val dt = ((now - last) / 1_000_000_000f).coerceAtMost(1f / 30f)
                NativeSpring.step(state, target, stiffness, damping, dt)
            }
            last = now

            val settled = abs(state[0] - target) < 0.001f && abs(state[1]) < 0.01f
            if (settled) {
                state[0] = target
                state[1] = 0f
                value = target
                return
            }
            value = state[0]
        }
    }

    companion object {
        const val STIFFNESS = 380f
        const val DAMPING = 34f
    }
}
