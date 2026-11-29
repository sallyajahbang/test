package com.example.blurlib

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.ViewTreeObserver
import kotlin.math.max

/**
 * Menampilkan blur realtime dari [blurTarget].
 *
 * Alur per frame:
 *  1. Main thread menggambar [blurTarget] ke bitmap kecil (downscale).
 *  2. Worker thread menjalankan blur di C++.
 *  3. Hasil dikembalikan ke main thread dan ditampilkan.
 * Hanya satu blur yang berjalan per view (busy flag), jadi tidak ada antrean yang menumpuk.
 * Jangan jadikan BlurView child dari blurTarget, karena akan terjadi feedback loop.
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
        set(value) { field = value.coerceIn(1, 4) }

    /** Batas capture per detik. */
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
    private val mainHandler = Handler(Looper.getMainLooper())
    private val dst = Rect()
    private val loc = IntArray(2)
    private val targetLoc = IntArray(2)
    private val pool = ArrayDeque<Bitmap>()
    private var front: Frame? = null
    private var busy = false
    private var attachedNow = false
    private var selfInvalidate = false
    private var lastCapture = 0L

    private class Frame(val bitmap: Bitmap, val src: Rect)

    private val preDrawListener = ViewTreeObserver.OnPreDrawListener {
        // Invalidate dari hasil blur sendiri tidak perlu memicu capture baru (mencegah loop).
        if (selfInvalidate) selfInvalidate = false else capture()
        true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attachedNow = true
        viewTreeObserver.addOnPreDrawListener(preDrawListener)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(preDrawListener)
        attachedNow = false
        front?.bitmap?.recycle()
        front = null
        pool.forEach { it.recycle() }
        pool.clear()
        super.onDetachedFromWindow()
    }

    private fun capture() {
        val target = blurTarget ?: return
        if (busy || !attachedNow || width <= 0 || height <= 0 || target.width <= 0 || target.height <= 0) return

        val now = SystemClock.uptimeMillis()
        if (now - lastCapture < 1000L / maxFps) return
        lastCapture = now

        val w = max(1, target.width / downscale)
        val h = max(1, target.height / downscale)
        val sx = w.toFloat() / target.width
        val sy = h.toFloat() / target.height

        val bmp = obtainBitmap(w, h)
        bmp.eraseColor(Color.TRANSPARENT)
        target.draw(Canvas(bmp).apply { scale(sx, sy) })

        getLocationInWindow(loc)
        target.getLocationInWindow(targetLoc)
        val left = loc[0] - targetLoc[0]
        val top = loc[1] - targetLoc[1]
        val src = Rect(
            (left * sx).toInt().coerceIn(0, w),
            (top * sy).toInt().coerceIn(0, h),
            ((left + width) * sx).toInt().coerceIn(0, w),
            ((top + height) * sy).toInt().coerceIn(0, h)
        )

        busy = true
        val r = radius
        val p = passes
        BlurWorker.handler.post {
            NativeBlur.blurInPlace(bmp, r, p)
            mainHandler.post { onBlurred(bmp, src) }
        }
    }

    private fun onBlurred(bmp: Bitmap, src: Rect) {
        busy = false
        if (!attachedNow) {
            bmp.recycle()
            return
        }
        front?.let { recycleOrPool(it.bitmap) }
        front = Frame(bmp, src)
        selfInvalidate = true
        invalidate()
    }

    private fun obtainBitmap(w: Int, h: Int): Bitmap {
        val reuse = pool.removeLastOrNull()
        if (reuse != null && reuse.width == w && reuse.height == h) return reuse
        reuse?.recycle()
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    }

    private fun recycleOrPool(b: Bitmap) {
        if (pool.size < 2) pool.addLast(b) else b.recycle()
    }

    override fun onDraw(canvas: Canvas) {
        front?.let { f ->
            if (!f.bitmap.isRecycled && !f.src.isEmpty) {
                dst.set(0, 0, width, height)
                canvas.drawBitmap(f.bitmap, f.src, dst, bitmapPaint)
            }
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), tintPaint)
    }
}
