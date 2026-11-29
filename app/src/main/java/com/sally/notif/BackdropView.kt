package com.sally.notif

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/**
 * Menggambar hasil blur layar di belakang view ini, dengan sudut membulat.
 * Koordinat dipetakan dari layar ke bitmap, jadi blur tepat di posisi view.
 */
class BackdropView(
    context: Context,
    private val radiusPx: Float,
    private val tintColor: Int
) : View(context) {

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val tintPaint = Paint().apply { color = tintColor }
    private val path = Path()
    private val rect = RectF()
    private val loc = IntArray(2)
    private val listener: () -> Unit = { invalidate() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        CaptureEngine.addListener(listener)
        CaptureEngine.retain()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        CaptureEngine.removeListener(listener)
        CaptureEngine.release()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        path.reset()
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        path.addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = CaptureEngine.latest
        canvas.save()
        canvas.clipPath(path)
        if (bmp != null && !bmp.isRecycled) {
            getLocationOnScreen(loc)
            val dm = resources.displayMetrics
            val sx = dm.widthPixels.toFloat() / bmp.width
            val sy = dm.heightPixels.toFloat() / bmp.height
            canvas.save()
            // Urutan: geser ke posisi view di layar, lalu skala bitmap kecil ke ukuran layar.
            canvas.translate(-loc[0].toFloat(), -loc[1].toFloat())
            canvas.scale(sx, sy)
            canvas.drawBitmap(bmp, 0f, 0f, bitmapPaint)
            canvas.restore()
        }
        canvas.drawPath(path, tintPaint)
        canvas.restore()
    }
}
