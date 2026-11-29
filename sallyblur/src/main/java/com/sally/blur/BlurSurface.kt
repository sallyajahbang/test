package com.sally.blur

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.util.AttributeSet
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.min

/** Gaya blur. radius: jarak sampel, passes: iterasi 0..8, tint: kadar putih 0..1. */
data class BlurStyle(
    val radius: Float = 1.5f,
    val passes: Int = 4,
    val tint: Float = 0.08f,
)

/**
 * Permukaan GL: menampilkan sumber (kamera atau gambar) dengan aspek terjaga,
 * dan mem-blur area yang didaftarkan lewat track(). Letakkan di paling bawah.
 * Butuh OpenGL ES 2.0 + FBO. Panggil onResume() dan onPause() dari Activity.
 */
class BlurSurface @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : GLSurfaceView(context, attrs), GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {

    /** Dipanggil di UI thread saat texture kamera siap. */
    var onTextureReady: ((SurfaceTexture) -> Unit)? = null

    /** Dipanggil sekali di UI thread ketika frame pertama tampil. */
    var onFirstFrame: (() -> Unit)? = null

    private class Tracked(
        val view: View,
        var cornerRadiusPx: Float,
        val listener: ViewTreeObserver.OnPreDrawListener,
    )

    // Hanya diakses dari UI thread
    private val tracked = LinkedHashMap<View, Tracked>()
    private var ratioAnimator: ValueAnimator? = null

    // Diset dari UI thread, dibaca di GL thread
    @Volatile private var srcW = 1920f
    @Volatile private var srcH = 1080f
    @Volatile private var ratioW = 3f
    @Volatile private var ratioH = 4f
    @Volatile private var style = BlurStyle()
    @Volatile private var rects = FloatArray(0)
    @Volatile private var background: Bitmap? = null
    @Volatile private var pendingBitmap: Bitmap? = null

    // Hanya di GL thread
    private val texMatrix = FloatArray(16)
    private var surfaceTexture: SurfaceTexture? = null
    private var surfW = 1
    private var surfH = 1
    private var imageReady = false
    private var imgW = 1
    private var imgH = 1
    private var firstFrameSent = false

    init {
        setEGLContextClientVersion(2)
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    // ---------- API publik ----------

    /** Ukuran sumber kamera apa adanya (sebelum rotasi). */
    fun setSourceSize(width: Int, height: Int) {
        srcW = width.toFloat()
        srcH = height.toFloat()
        requestRender()
    }

    /** Gunakan gambar sebagai sumber, misalnya latar. Null untuk kembali ke kamera. */
    fun setBackgroundBitmap(bitmap: Bitmap?) {
        background = bitmap
        pendingBitmap = bitmap
        requestRender()
    }

    fun setAspect(w: Float, h: Float) {
        ratioW = w
        ratioH = h
        requestRender()
    }

    fun setRatio(w: Int, h: Int) = setAspect(w.toFloat(), h.toFloat())

    /** Transisi rasio halus. onEnd dipanggil saat selesai. */
    fun animateRatio(w: Int, h: Int, durationMs: Long = 380L, onEnd: (() -> Unit)? = null) {
        ratioAnimator?.cancel()
        val fromW = ratioW
        val fromH = ratioH
        ratioAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val t = it.animatedFraction
                setAspect(fromW + (w - fromW) * t, fromH + (h - fromH) * t)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) { onEnd?.invoke() }
            })
            start()
        }
    }

    fun setStyle(newStyle: BlurStyle) {
        style = newStyle
        requestRender()
    }

    /** Daftarkan area kaca. Pakai CAPSULE untuk bentuk pil/lingkaran. */
    fun track(view: View, cornerRadiusPx: Float = 0f) {
        tracked[view]?.let {
            it.cornerRadiusPx = cornerRadiusPx
            refresh()
            return
        }
        val listener = ViewTreeObserver.OnPreDrawListener { refresh(); true }
        tracked[view] = Tracked(view, cornerRadiusPx, listener)
        view.viewTreeObserver.addOnPreDrawListener(listener)
        refresh()
    }

    fun untrack(view: View) {
        val t = tracked.remove(view) ?: return
        if (t.view.viewTreeObserver.isAlive) {
            t.view.viewTreeObserver.removeOnPreDrawListener(t.listener)
        }
        refresh()
    }

    // ---------- Penghitungan area (UI thread) ----------

    private fun refresh() {
        val origin = IntArray(2)
        getLocationOnScreen(origin)

        val out = FloatArray(MAX_REGIONS * 5)
        var n = 0
        for (t in tracked.values) {
            if (n >= MAX_REGIONS) break
            val v = t.view
            if (!v.isShown || v.width == 0 || v.height == 0) continue

            val loc = IntArray(2)
            v.getLocationOnScreen(loc)
            val left = (loc[0] - origin[0]).toFloat()
            val top = (loc[1] - origin[1]).toFloat()
            val w = v.width.toFloat()
            val h = v.height.toFloat()
            val radius = if (t.cornerRadiusPx < 0f) min(w, h) / 2f else t.cornerRadiusPx

            val b = n * 5
            out[b] = left
            out[b + 1] = (height - (top + h))
            out[b + 2] = w
            out[b + 3] = h
            out[b + 4] = radius
            n++
        }
        rects = out.copyOf(n * 5)
        requestRender()
    }

    // ---------- Renderer (GL thread) ----------

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val texId = BlurNative.nativeInit()
        val st = SurfaceTexture(texId)
        st.setOnFrameAvailableListener(this)
        surfaceTexture = st
        imageReady = false
        firstFrameSent = false
        pendingBitmap = background
        post { onTextureReady?.invoke(st) }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfW = width
        surfH = height
    }

    override fun onDrawFrame(gl: GL10?) {
        val bmp = pendingBitmap
        if (bmp != null) {
            pendingBitmap = null
            uploadBitmap(bmp)
            imgW = bmp.width
            imgH = bmp.height
            imageReady = true
        }

        val sw: Float
        val sh: Float
        if (imageReady) {
            sw = imgW.toFloat()
            sh = imgH.toFloat()
        } else {
            val st = surfaceTexture ?: return
            st.updateTexImage()
            st.getTransformMatrix(texMatrix)
            sw = srcW
            sh = srcH
        }

        val r = rects
        val s = style
        val params = floatArrayOf(
            surfW.toFloat(), surfH.toFloat(),
            sw, sh,
            ratioW, ratioH,
            s.radius, s.passes.coerceIn(0, 8).toFloat(), s.tint,
            (r.size / 5).toFloat(),
            if (imageReady) 1f else 0f,
        )
        BlurNative.nativeDraw(texMatrix, params, r)

        if (!firstFrameSent) {
            firstFrameSent = true
            post { onFirstFrame?.invoke() }
        }
    }

    private fun uploadBitmap(bmp: Bitmap) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, BlurNative.nativeImageTexture())
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    override fun onFrameAvailable(st: SurfaceTexture) {
        requestRender()
    }

    companion object {
        const val MAX_REGIONS = 8
        /** Radius khusus: bentuk kapsul (pil atau lingkaran). */
        const val CAPSULE = -1f
    }
}
