package com.sally.blur

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.widget.FrameLayout
import kotlin.math.max

/**
 * View kaca. Saat dilampirkan ke window, area-nya otomatis didaftarkan ke
 * BlurSurface sehingga di belakangnya di-blur di GPU.
 */
class BlurView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private var cornerPx = 0f

    /** Surface yang menampilkan blur. Set sebelum atau sesudah view ditampilkan. */
    var surface: BlurSurface? = null
        set(value) {
            if (field === value) return
            if (isAttachedToWindow) field?.untrack(this)
            field = value
            if (isAttachedToWindow) value?.track(this, cornerPx)
        }

    /** Sudut membulat dalam dp. Harus sama dengan bentuk background. */
    var cornerRadiusDp: Float = 0f
        set(value) {
            field = value
            cornerPx = value * resources.displayMetrics.density
            background = glassBackground()
            if (isAttachedToWindow) surface?.track(this, cornerPx)
        }

    init {
        background = glassBackground()
    }

    private fun glassBackground() = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = cornerPx
        setColor(0x1AFFFFFF)
        setStroke(max(1, (resources.displayMetrics.density * 0.5f).toInt()), 0x59FFFFFF)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        surface?.track(this, cornerPx)
    }

    override fun onDetachedFromWindow() {
        surface?.untrack(this)
        super.onDetachedFromWindow()
    }
}
