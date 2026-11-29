package com.example.blurlib

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi
import kotlin.math.max

/**
 * Blur realtime dari [blurTarget], dengan opsi efek liquid glass.
 *
 * Alur:
 *  1. Main thread menggambar [blurTarget] ke bitmap kecil (downscale).
 *  2. Worker thread menjalankan blur di C++.
 *  3a. Android 13+ dan [liquid] aktif: AGSL shader menggambar efek di GPU.
 *  3b. Android 10-12 dan [liquid] aktif: worker juga menjalankan versi CPU dari efeknya.
 * Hanya satu blur aktif per view, jadi antrean tidak menumpuk.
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
        set(value) { field = value.coerceIn(1, 4) }

    /** Batas capture per detik. */
    var maxFps: Int = 30
        set(value) { field = max(1, value) }

    /** Aktifkan efek liquid glass (refraksi, noise, highlight di tepi). */
    var liquid: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    /** Corner radius dalam px layar. */
    var cornerRadius: Float = 0f
        set(value) {
            field = max(0f, value)
            invalidate()
        }

    /** Lebar area tepi tempat distorsi terjadi, dalam px layar. */
    var edgeWidth: Float = 24f
        set(value) {
            field = max(1f, value)
            invalidate()
        }

    /** Kekuatan refraksi di tepi, dalam px layar. */
    var refraction: Float = 10f
        set(value) {
            field = max(0f, value)
            invalidate()
        }

    /** Tint untuk mode biasa (non-liquid). Mode liquid memakai white tint tetap di shader. */
    var tintColor: Int = Color.argb(60, 255, 255, 255)
        set(value) {
            field = value
            tintPaint.color = value
            invalidate()
        }

    private val tintPaint = Paint().apply { color = Color.argb(60, 255, 255, 255) }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shaderPaint = Paint()
    private val clipPath = Path()
    private val rectF = RectF()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val dst = Rect()
    private val loc = IntArray(2)
    private val targetLoc = IntArray(2)
    private val pool = ArrayDeque<Bitmap>()
    private var front: Frame? = null
    private var runtime: RuntimeShader? = null
    private var busy = false
    private var attachedNow = false
    private var selfInvalidate = false
    private var lastCapture = 0L

    private class Frame(val bitmap: Bitmap, val src: Rect, val pooled: Boolean) {
        var contentShader: BitmapShader? = null
    }

    private val preDrawListener = ViewTreeObserver.OnPreDrawListener {
        // Invalidate dari hasil blur sendiri tidak memicu capture baru (mencegah loop).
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
        front?.let { it.bitmap.recycle() }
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
        if (src.isEmpty) {
            recycleOrPool(bmp)
            return
        }

        busy = true
        val r = radius
        val p = passes
        val cpuLiquid = liquid && Build.VERSION.SDK_INT < 33
        val cr = cornerRadius * sx
        val er = edgeWidth * sx
        val rf = refraction * sx
        BlurWorker.handler.post {
            NativeBlur.blurInPlace(bmp, r, p)
            if (cpuLiquid) {
                val crop = Bitmap.createBitmap(bmp, src.left, src.top, src.width(), src.height())
                if (crop !== bmp) bmp.recycle()
                NativeBlur.liquidInPlace(crop, cr, er, rf, LIGHT_X, LIGHT_Y)
                mainHandler.post { onBlurred(crop, Rect(0, 0, crop.width, crop.height), pooled = false) }
            } else {
                mainHandler.post { onBlurred(bmp, src, pooled = true) }
            }
        }
    }

    private fun onBlurred(bmp: Bitmap, src: Rect, pooled: Boolean) {
        busy = false
        if (!attachedNow) {
            bmp.recycle()
            return
        }
        front?.let { release(it) }
        front = Frame(bmp, src, pooled)
        selfInvalidate = true
        invalidate()
    }

    private fun obtainBitmap(w: Int, h: Int): Bitmap {
        val reuse = pool.removeLastOrNull()
        if (reuse != null && reuse.width == w && reuse.height == h) return reuse
        reuse?.recycle()
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    }

    private fun release(f: Frame) {
        if (f.pooled) recycleOrPool(f.bitmap) else f.bitmap.recycle()
    }

    private fun recycleOrPool(b: Bitmap) {
        if (pool.size < 2 && !b.isRecycled) pool.addLast(b) else b.recycle()
    }

    override fun onDraw(canvas: Canvas) {
        val f = front
        if (f == null || f.bitmap.isRecycled || f.src.isEmpty || width <= 0 || height <= 0) return

        if (liquid && Build.VERSION.SDK_INT >= 33) {
            drawLiquid(canvas, f)
            return
        }

        canvas.save()
        if (cornerRadius > 0f) {
            rectF.set(0f, 0f, width.toFloat(), height.toFloat())
            clipPath.reset()
            clipPath.addRoundRect(rectF, cornerRadius, cornerRadius, Path.Direction.CW)
            canvas.clipPath(clipPath)
        }
        dst.set(0, 0, width, height)
        canvas.drawBitmap(f.bitmap, f.src, dst, bitmapPaint)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), tintPaint)
        canvas.restore()
    }

    @RequiresApi(33)
    private fun drawLiquid(canvas: Canvas, f: Frame) {
        val s = runtime ?: RuntimeShader(LiquidShader.SOURCE).also { runtime = it }
        val content = f.contentShader
            ?: BitmapShader(f.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { f.contentShader = it }

        s.setInputShader("content", content)
        s.setFloatUniform("size", width.toFloat(), height.toFloat())
        s.setFloatUniform("origin", f.src.left.toFloat(), f.src.top.toFloat())
        s.setFloatUniform("region", f.src.width().toFloat(), f.src.height().toFloat())
        s.setFloatUniform("radius", cornerRadius)
        s.setFloatUniform("edge", edgeWidth)
        s.setFloatUniform("refraction", refraction)
        s.setFloatUniform("light", LIGHT_X, LIGHT_Y)

        shaderPaint.shader = s
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shaderPaint)
        shaderPaint.shader = null
    }

    private companion object {
        // Arah cahaya dari kiri atas, sudah ter-normalisasi.
        const val LIGHT_X = -0.5f
        const val LIGHT_Y = -0.866f
    }
}
