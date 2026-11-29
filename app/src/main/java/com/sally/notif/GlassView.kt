package com.sally.notif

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
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import kotlin.math.max

/**
 * Kaca blur realtime dengan anak view di atasnya (port dari BlurView VaultLauncher).
 * Konten layar di belakang view digambar dari CaptureEngine, dengan sudut membulat.
 */
class GlassView(context: Context) : FrameLayout(context) {

    /** Efek liquid glass. Android 13+ lewat AGSL, Android 10-12 lewat C++. */
    var liquid: Boolean = true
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

    /** Lebar tepi tempat distorsi terjadi, dalam px layar. */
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

    /** Tint di atas blur, untuk mode tanpa liquid. */
    var tintColor: Int = Color.TRANSPARENT
        set(value) {
            field = value
            tintPaint.color = value
            invalidate()
        }

    /** Posisi view di layar, dibaca CaptureEngine untuk memilih area blur. */
    @Volatile
    var screenRect: Rect = Rect()
        private set

    private var frame: Bitmap? = null
    private var cpu: Bitmap? = null
    private val src = Rect()
    private val dst = Rect()
    private val loc = IntArray(2)
    private val rectF = RectF()
    private val clipPath = Path()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val tintPaint = Paint()
    private val shaderPaint = Paint()
    private var runtime: RuntimeShader? = null
    private var contentShader: BitmapShader? = null
    private var shaderSource: Bitmap? = null

    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        getLocationOnScreen(loc)
        val r = Rect(loc[0], loc[1], loc[0] + width, loc[1] + height)
        if (r != screenRect) screenRect = r
        true
    }

    init {
        setWillNotDraw(false)
    }

    /** Dipanggil CaptureEngine di main thread. [full] null berarti tidak ada frame. */
    fun onFrame(full: Bitmap?, area: Rect, cropped: Bitmap?) {
        if (cpu !== cropped) cpu?.recycle()
        cpu = cropped
        frame = full
        if (full == null) src.setEmpty() else src.set(area)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(preDraw)
        CaptureEngine.register(this)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(preDraw)
        CaptureEngine.unregister(this)
        cpu?.recycle()
        cpu = null
        frame = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.save()
        if (cornerRadius > 0f) {
            rectF.set(0f, 0f, w, h)
            clipPath.reset()
            clipPath.addRoundRect(rectF, cornerRadius, cornerRadius, Path.Direction.CW)
            canvas.clipPath(clipPath)
        }
        drawGlass(canvas, w, h)
        canvas.restore()
    }

    private fun drawGlass(canvas: Canvas, w: Float, h: Float) {
        val f = frame ?: return
        if (f.isRecycled || src.isEmpty) return

        if (liquid && Build.VERSION.SDK_INT >= 33) {
            drawLiquid(canvas, f)
            return
        }

        dst.set(0, 0, width, height)
        val c = cpu
        if (liquid && c != null && !c.isRecycled) {
            canvas.drawBitmap(c, null, dst, bitmapPaint)
        } else {
            canvas.drawBitmap(f, src, dst, bitmapPaint)
            canvas.drawRect(0f, 0f, w, h, tintPaint)
        }
    }

    @RequiresApi(33)
    private fun drawLiquid(canvas: Canvas, f: Bitmap) {
        val s = runtime ?: RuntimeShader(LiquidShader.SOURCE).also { runtime = it }
        val content = contentShader?.takeIf { shaderSource === f }
            ?: BitmapShader(f, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
                contentShader = it
                shaderSource = f
            }

        s.setInputShader("content", content)
        s.setFloatUniform("size", width.toFloat(), height.toFloat())
        s.setFloatUniform("origin", src.left.toFloat(), src.top.toFloat())
        s.setFloatUniform("region", src.width().toFloat(), src.height().toFloat())
        s.setFloatUniform("radius", cornerRadius)
        s.setFloatUniform("edge", edgeWidth)
        s.setFloatUniform("refraction", refraction)
        s.setFloatUniform("light", LIGHT_X, LIGHT_Y)

        shaderPaint.shader = s
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shaderPaint)
        shaderPaint.shader = null
    }

    private companion object {
        const val LIGHT_X = -0.5f
        const val LIGHT_Y = -0.866f
    }
}
