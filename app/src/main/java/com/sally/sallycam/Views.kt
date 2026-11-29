package com.sally.sallycam

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.content.ContextCompat
import kotlin.math.min

/** Tombol bulat dengan latar gelap transparan dan animasi tekan. */
class RoundButton @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : AppCompatImageButton(context, attrs) {
    init {
        background = ContextCompat.getDrawable(context, R.drawable.bg_round)
        scaleType = ImageView.ScaleType.CENTER
        val p = context.dp(10)
        setPadding(p, p, p, p)
        pressScale()
    }
}

/** Tombol shutter: putih (foto), merah (video), kotak merah (sedang merekam). */
class ShutterButton @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var videoMode = false
        set(value) { field = value; invalidate() }

    var recording = false
        set(value) { field = value; invalidate() }

    private val density = resources.displayMetrics.density
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4 * density
        color = Color.WHITE
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val box = RectF()

    init { pressScale(0.9f) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = (84 * density).toInt()
        setMeasuredDimension(
            resolveSize(size, widthMeasureSpec),
            resolveSize(size, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val outer = min(width, height) / 2f - 4 * density

        canvas.drawCircle(cx, cy, outer, ring)
        fill.color = if (videoMode) RED else Color.WHITE

        if (recording) {
            val s = outer * 0.5f
            box.set(cx - s, cy - s, cx + s, cy + s)
            canvas.drawRoundRect(box, 6 * density, 6 * density, fill)
        } else {
            canvas.drawCircle(cx, cy, outer * 0.78f, fill)
        }
    }

    companion object {
        private val RED = Color.parseColor("#E53935")
    }
}
