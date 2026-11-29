package com.sally.blur

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.min

/**
 * Gaya liquid glass.
 * radius: jarak sampel Kawase, makin besar makin kabur.
 * passes: iterasi blur, 0..8.
 * tint: kadar putih di atas kaca, 0..1.
 * refraction: kekuatan pembiasan di tepi (0 = tanpa lensa).
 * edgeDp: lebar zona tepi lensa dan highlight.
 */
data class BlurStyle(
    val radius: Float = 2.0f,
    val passes: Int = 4,
    val tint: Float = 0.06f,
    val refraction: Float = 1.0f,
    val edgeDp: Float = 18f,
)

/**
 * Permukaan GL: preview kamera (aspek terjaga) + liquid glass di area yang didaftarkan.
 * Letakkan di paling bawah, di bawah semua UI. Butuh OpenGL ES 2.0 + FBO.
 * Panggil onResume() dan onPause() dari Activity.
 */
class BlurSurface @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : GLSurfaceView(context, attrs), GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {

    /** Dipanggil di UI thread saat texture kamera siap. Berikan ke CameraX. */
    var onTextureReady: ((SurfaceTexture) -> Unit)? = null

    /** Dipanggil sekali di UI thread ketika frame kamera pertama sudah tampil. */
    var onFirstFrame: (() -> Unit)? = null

    private class Tracked(
        val view: View,
        var cornerRadiusPx: Float,
        val listener: ViewTreeObserver.OnPreDrawListener,
    )

    private val density = resources.displayMetrics.density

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

    // Hanya di GL thread
    private val texMatrix = FloatArray(16)
    private var surfaceTexture: SurfaceTexture? = null
    private var surfW = 1
    private var surfH = 1
    private var firstFrameSent = false

    init {
        setEGLContextClientVersion(2)
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    // ---------- API publik ----------

    /** Ukuran buffer kamera (preview) apa adanya, sebelum rotasi. */
    fun setSourceSize(width: Int, height: Int) {
        srcW = width.toFloat()
        srcH = height.toFloat()
        requestRender()
    }

    /** Rasio tampilan langsung, misalnya 3 dan 4 untuk 3:4. */
    fun setAspect(w: Float, h: Float) {
        ratioW = w
        ratioH = h
        requestRender()
    }

    fun setRatio(w: Int, h: Int) = setAspect(w.toFloat(), h.toFloat())

    /** Transisi rasio yang halus. onEnd dipanggil saat animasi selesai. */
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

    /**
     * Daftarkan view sebagai area kaca. Pakai CAPSULE untuk bentuk pil/lingkaran
     * (radius = setengah sisi terpendek), atau nilai px untuk sudut biasa.
     */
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
            out[b + 1] = (height - (top + h))   // GL: origin kiri-bawah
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
        firstFrameSent = false
        post { onTextureReady?.invoke(st) }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfW = width
        surfH = height
    }

    override fun onDrawFrame(gl: GL10?) {
        val st = surfaceTexture ?: return
        st.updateTexImage()
        st.getTransformMatrix(texMatrix)

        val r = rects
        val s = style
        val params = floatArrayOf(
            surfW.toFloat(), surfH.toFloat(),
            srcW, srcH,
            ratioW, ratioH,
            s.radius, s.passes.coerceIn(0, 8).toFloat(), s.tint,
            (r.size / 5).toFloat(),
            max(s.edgeDp * density, 1f), s.refraction,
        )
        BlurNative.nativeDraw(texMatrix, params, r)

        if (!firstFrameSent) {
            firstFrameSent = true
            post { onFirstFrame?.invoke() }
        }
    }

    override fun onFrameAvailable(st: SurfaceTexture) {
        requestRender()
    }

    companion object {
        const val MAX_REGIONS = 8
        /** Nilai radius khusus: bentuk kapsul (pil atau lingkaran). */
        const val CAPSULE = -1f
    }
}
