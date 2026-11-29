package com.sally.blur

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.widget.FrameLayout
import kotlin.math.min

/**
 * View kaca. Saat dilampirkan ke window, area-nya didaftarkan ke BlurSurface
 * dan dirender sebagai liquid glass di GPU.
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
        setColor(0x14FFFFFF)
    }

    /** Surface yang menampilkan kaca. */
    var surface: BlurSurface? = null
        set(value) {
            if (field === value) return
            if (isAttachedToWindow) field?.untrack(this)
            field = value
            if (isAttachedToWindow) value?.track(this, radiusArg())
        }

    /** Bentuk kapsul: pil atau lingkaran (kalau sisi sama). */
    var capsule: Boolean = false
        set(value) {
            field = value
            updateFill()
            refreshTrack()
        }

    /** Sudut membulat dalam dp (dipakai bila capsule = false). */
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
