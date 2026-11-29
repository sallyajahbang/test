package com.example.blurlib

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.ViewTreeObserver
import kotlin.math.max

/**
 * View yang menampilkan blur dari [blurTarget] secara realtime.
 * Jangan jadikan BlurView sebagai child dari blurTarget, karena akan terjadi feedback loop.
 */
class BlurView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var blurTarget: View? = null

    /** Faktor pengecilan sebelum blur. Makin besar makin cepat, makin kasar. */
    var downscale: Int = 4
        set(value) { field = max(1, value) }

    var radius: Int = 8
        set(value) { field = value.coerceIn(1, 64) }

    /** Jumlah pass box blur. 3 pass sudah mendekati Gaussian. */
    var passes: Int = 3

    /** Batas update blur per detik. */
    var maxFps: Int = 30
        set(value) { field = max(1, value) }

    var tintColor: Int = Color.argb(60, 255, 255, 255)
        set(value) {
            field = value
            tintPaint.color = value
            invalidate()
        }

    private val tintPaint = Paint().apply { color = Color.argb(60, 255, 255, 255) }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var blurred: Bitmap? = null
    private val srcRect = Rect()
    private val dstRect = Rect()
    private val location = IntArray(2)
    private val targetLocation = IntArray(2)
    private var lastCapture = 0L
    private var capturing = false

    private val preDrawListener = ViewTreeObserver.OnPreDrawListener {
        captureIfNeeded()
        true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(preDrawListener)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(preDrawListener)
        blurred?.recycle()
        blurred = null
        super.onDetachedFromWindow()
    }

    private fun captureIfNeeded() {
        val target = blurTarget ?: return
        if (capturing || width <= 0 || height <= 0 || target.width <= 0 || target.height <= 0) return

        val now = SystemClock.uptimeMillis()
        if (now - lastCapture < 1000L / maxFps) return
        lastCapture = now
        capturing = true

        try {
            val w = max(1, target.width / downscale)
            val h = max(1, target.height / downscale)
            val sx = w.toFloat() / target.width
            val sy = h.toFloat() / target.height

            var bmp = blurred
            if (bmp == null || bmp.width != w || bmp.height != h) {
                bmp?.recycle()
                bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                blurred = bmp
            }

            // 1. Gambar target ke bitmap kecil
            bmp.eraseColor(Color.TRANSPARENT)
            val canvas = Canvas(bmp)
            canvas.scale(sx, sy)
            target.draw(canvas)

            // 2. Blur di C++
            NativeBlur.blurInPlace(bmp, radius, passes)

            // 3. Hitung area di bawah view ini (koordinat lokal target)
            getLocationInWindow(location)
            target.getLocationInWindow(targetLocation)
            val left = location[0] - targetLocation[0]
            val top = location[1] - targetLocation[1]
            srcRect.set(
                (left * sx).toInt().coerceIn(0, w),
                (top * sy).toInt().coerceIn(0, h),
                ((left + width) * sx).toInt().coerceIn(0, w),
                ((top + height) * sy).toInt().coerceIn(0, h)
            )

            invalidate()
        } finally {
            capturing = false
        }
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = blurred
        if (bmp != null && !bmp.isRecycled && !srcRect.isEmpty) {
            dstRect.set(0, 0, width, height)
            canvas.drawBitmap(bmp, srcRect, dstRect, bitmapPaint)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), tintPaint)
    }
}
