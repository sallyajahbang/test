package com.sally.blur

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.View
import android.view.ViewTreeObserver
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.min

/**
 * Pengaturan efek blur kaca.
 * radius: jarak sampel Kawase, makin besar makin kabur (default 1.5).
 * passes: jumlah iterasi blur, 1..8 (default 4).
 * tint: kadar putih di atas blur, 0..1 (default 0.08).
 */
data class BlurStyle(
    val radius: Float = 1.5f,
    val passes: Int = 4,
    val tint: Float = 0.08f,
)

/**
 * Permukaan GL yang menampilkan preview kamera dan blur GPU di area view yang
 * didaftarkan. Letakkan di bawah semua UI. Hanya butuh OpenGL ES 2.0 + FBO,
 * sehingga berjalan di Android 10 (API 29) ke atas.
 *
 * Panggil onResume() dan onPause() dari Activity seperti GLSurfaceView biasa.
 */
class BlurSurface @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : GLSurfaceView(context, attrs), GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {

    /** Dipanggil di UI thread saat texture kamera siap. Berikan ke CameraX. */
    var onTextureReady: ((SurfaceTexture) -> Unit)? = null

    private class Tracked(
        val view: View,
        var cornerRadiusPx: Float,
        val listener: ViewTreeObserver.OnPreDrawListener,
    )

    // Diakses hanya dari UI thread
    private val tracked = LinkedHashMap<View, Tracked>()

    // Diset dari UI thread, dibaca di GL thread
    @Volatile private var srcShort = 1080f
    @Volatile private var srcLong = 1440f
    @Volatile private var ratioW = 3f
    @Volatile private var ratioH = 4f
    @Volatile private var style = BlurStyle()
    @Volatile private var rects = FloatArray(0)

    // Hanya di GL thread
    private val texMatrix = FloatArray(16)
    private var surfaceTexture: SurfaceTexture? = null
    private var surfW = 1
    private var surfH = 1

    init {
        setEGLContextClientVersion(2)
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    // ---------- API publik ----------

    /** Ukuran sumber kamera (preview), dalam piksel. Urutan bebas. */
    fun setSourceSize(width: Int, height: Int) {
        srcShort = min(width, height).toFloat()
        srcLong = max(width, height).toFloat()
        requestRender()
    }

    /** Rasio tampilan, misalnya 3:4. Preview langsung berubah tanpa rebind kamera. */
    fun setRatio(w: Int, h: Int) {
        ratioW = w.toFloat()
        ratioH = h.toFloat()
        requestRender()
    }

    fun setStyle(newStyle: BlurStyle) {
        style = newStyle
        requestRender()
    }

    /**
     * Daftarkan view sebagai area kaca. Area di bawahnya akan di-blur di GPU.
     * Aman dipanggil berulang: radius akan diperbarui.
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

    /** Hentikan blur untuk view ini. Dipanggil otomatis oleh BlurView saat lepas dari window. */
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

            val b = n * 5
            out[b] = left
            // GL: origin di kiri-bawah
            out[b + 1] = (height - (top + v.height))
            out[b + 2] = v.width.toFloat()
            out[b + 3] = v.height.toFloat()
            out[b + 4] = t.cornerRadiusPx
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
            srcShort, srcLong,
            ratioW, ratioH,
            s.radius, s.passes.coerceIn(0, 8).toFloat(), s.tint,
            (r.size / 5).toFloat(),
        )
        BlurNative.nativeDraw(texMatrix, params, r)
    }

    override fun onFrameAvailable(st: SurfaceTexture) {
        requestRender()
    }

    companion object {
        const val MAX_REGIONS = 8
    }
}
