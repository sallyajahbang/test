package com.sally.blur

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.widget.FrameLayout
import kotlin.math.min

/**
 * View yang area-nya diblur oleh BlurSurface. Otomatis didaftarkan saat
 * dilampirkan ke window dan dilepas saat lepas.
 */
open class BlurView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private var cornerPx = 0f
    private val fill = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(0x1AFFFFFF)
    }

    /** Surface yang mem-blur area ini. */
    var surface: BlurSurface? = null
        set(value) {
            if (field === value) return
            if (isAttachedToWindow) field?.untrack(this)
            field = value
            if (isAttachedToWindow) value?.track(this, radiusArg())
        }

    /** Bentuk kapsul: pil, atau lingkaran jika persegi. */
    var capsule: Boolean = false
        set(value) {
            field = value
            updateFill()
            refreshTrack()
        }

    /** Sudut membulat dalam dp (dipakai jika capsule = false). */
    var cornerRadiusDp: Float = 0f
        set(value) {
            field = value
            cornerPx = value * density
            updateFill()
            refreshTrack()
        }

    init {
        background = fill
    }

    private fun radiusArg(): Float = if (capsule) BlurSurface.CAPSULE else cornerPx

    private fun refreshTrack() {
        if (isAttachedToWindow) surface?.track(this, radiusArg())
    }

    private fun updateFill() {
        fill.cornerRadius = if (capsule) min(width, height) / 2f else cornerPx
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateFill()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        surface?.track(this, radiusArg())
    }

    override fun onDetachedFromWindow() {
        surface?.untrack(this)
        super.onDetachedFromWindow()
    }
}
