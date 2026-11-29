package com.sally.customcam

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLDisplay
import android.opengl.EGLContext
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import com.sally.blurkit.BlurRegion
import com.sally.blurkit.GlUtil
import com.sally.blurkit.RealtimeBlur
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

private const val TAG = "SallyCam"

/**
 * Renderer preview & perekaman:
 *  - Frame kamera (OES) difilter realtime di GLSL.
 *  - Efek bokeh realtime (blur radial dari titik fokus), bisa dimatikan.
 *  - Preview di-letterbox sesuai rasio dan digeser sedikit ke atas.
 *  - Saat merekam, hasil yang sama juga dikirim ke Surface encoder (MediaRecorder)
 *    lewat EGL window surface kedua pada konteks GL yang sama.
 *
 * Catatan rotasi: SurfaceTexture.getTransformMatrix() sudah memuat rotasi sensor,
 * jadi shader hanya menambahkan koreksi rotasi layar (displayDegrees).
 */
class CameraRenderer(
    private val glView: GLSurfaceView,
    private val onSurfaceReady: (Surface) -> Unit
) : GLSurfaceView.Renderer {

    /** 0 None, 1 Grayscale, 2 Warm, 3 Contrast */
    @Volatile var filterMode: Int = 0
    @Volatile var regions: List<BlurRegion> = emptyList()
    @Volatile var displayDegrees: Int = 0
    /** Error encoder terakhir (null = tidak ada). */
    @Volatile var encoderError: String? = null
        private set
    @Volatile var bokehEnabled: Boolean = false

    /** Stabilizer (giroskop). Berlaku untuk preview dan video yang direkam. */
    @Volatile var stabilizer: Stabilizer? = null
    @Volatile var stabEnabled: Boolean = false
    /** Zoom digital saat ini (1 = tanpa zoom). Dipakai untuk penajaman dan sudut pandang stabilizer. */
    @Volatile var zoom: Float = 1f
    /** Sudut pandang sensor (rad) dari karakteristik kamera; nilai awal bila tidak tersedia. */
    @Volatile var fovSensorW: Float = 1.2f
    @Volatile var fovSensorH: Float = 0.9f
    /** Rasio tujuan (landscape, w/h) dari pilihan pengguna. Berubah halus, tanpa membuka ulang kamera. */
    @Volatile var targetAspect: Float = 4f / 3f
    /** Apakah perangkat punya OIS (stabilisasi optik) di kamera ini. */
    @Volatile var hasOis: Boolean = false
    private val stabRot = floatArrayOf(1f, 0f, 0f, 1f)
    private val stabOffset = floatArrayOf(0f, 0f)
    private var frameStabScale = 1f
    private var lastStabNs = 0L
    // Animasi rasio dan crop buffer kamera ke rasio tampilan
    private var curAspect = 0f
    private var lastAspectNs = 0L
    private var cropX = 1f
    private var cropY = 1f

    /** Kecerahan keseluruhan, dipakai untuk transisi ganti lensa (0 = hitam, 1 = normal). */
    @Volatile var fade: Float = 1f

    /** Dipanggil sekali pada frame kamera pertama setelah [awaitFrame]. Dipanggil dari thread listener. */
    @Volatile var onFirstFrame: (() -> Unit)? = null
    @Volatile private var framePending = false
    @Volatile private var sampleFocus = true
    private val focusColor = floatArrayOf(0.5f, 0.5f, 0.5f)

    /** Geser preview ke atas, fraksi dari tinggi view. */
    @Volatile var previewShift: Float = 0.05f

    /** Area (x, y, w, h) preview dalam pixel GL, dipakai untuk memetakan sentuhan. */
    @Volatile var lastFit: IntArray = intArrayOf(0, 0, 1, 1)

    /** Titik fokus untuk bokeh, koordinat konten 0..1 (y ke atas). */
    @Volatile private var focusX = 0.5f
    @Volatile private var focusY = 0.5f

    @Volatile private var bufW = 1280
    @Volatile private var bufH = 720
    @Volatile private var sensorOrientation = 90
    @Volatile private var mirror = false
    @Volatile private var encoding = false

    @Volatile var surface: Surface? = null
        private set

    private var blurPreview = RealtimeBlur()
    private var blurVideo: RealtimeBlur? = null
    private var camShader: GlUtil.Shader? = null
    private var bokehShader: GlUtil.Shader? = null
    private var oesTex = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var sceneTarget: GlUtil.RenderTarget? = null
    private var videoTarget: GlUtil.RenderTarget? = null
    private var videoW = 0
    private var videoH = 0
    private var viewW = 0
    private var viewH = 0
    private val stMatrix = FloatArray(16)
    private val rotMatrix = floatArrayOf(1f, 0f, 0f, 1f)

    private var eglDisplay: EGLDisplay? = null
    private var eglContext: EGLContext? = null
    private var previewEglSurface: EGLSurface? = null
    private var encSurface: EGLSurface? = null

    /** Dipanggil dari UI thread sebelum kamera dibuka. */
    fun configure(width: Int, height: Int, orientation: Int, front: Boolean) {
        bufW = width
        bufH = height
        sensorOrientation = orientation
        mirror = front
        surfaceTexture?.setDefaultBufferSize(width, height)
    }

    /** Apakah konten tampil potret (setelah rotasi sensor & layar). */
    fun isContentPortrait(): Boolean {
        val total = totalRotation(sensorOrientation, displayDegrees, mirror)
        return total == 90 || total == 270
    }

    /** Pemetaan titik fokus dari sentuhan (koordinat konten, y ke atas). */
    fun setFocus(u: Float, vTopDown: Float) {
        focusX = u
        focusY = 1f - vTopDown
        sampleFocus = true
    }

    /** Titik fokus untuk foto: (u, v) dengan v dari atas, koordinat 0..1. */
    fun photoFocus(): FloatArray = floatArrayOf(focusX, 1f - focusY)

    /** Tandai bahwa frame kamera berikutnya adalah frame pertama setelah kamera dibuka ulang. */
    fun awaitFrame() {
        framePending = true
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Konteks GL baru: semua objek GL lama sudah tidak valid
        blurPreview = RealtimeBlur().also { it.init() }
        blurVideo = null
        videoTarget = null
        encSurface = null
        encoding = false
        camShader = GlUtil.Shader(VS_CAMERA, FS_CAMERA)
        bokehShader = GlUtil.Shader(VS_PASS, FS_BOKEH)
        oesTex = GlUtil.createOesTexture()
        sceneTarget = null

        surface?.release()
        surfaceTexture?.release()
        val st = SurfaceTexture(oesTex).apply {
            setDefaultBufferSize(bufW, bufH)
            setOnFrameAvailableListener {
                if (framePending) {
                    framePending = false
                    onFirstFrame?.invoke()
                }
                glView.requestRender()
            }
        }
        surfaceTexture = st
        val s = Surface(st)
        surface = s

        glClearColor(0f, 0f, 0f, 1f)
        onSurfaceReady(s)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewW = width
        viewH = height
        sceneTarget?.release()
        sceneTarget = GlUtil.RenderTarget(width, height)
        blurPreview.setSize(width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        previewEglSurface = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        eglDisplay = EGL14.eglGetCurrentDisplay()
        eglContext = EGL14.eglGetCurrentContext()

        val st = surfaceTexture ?: return
        val target = sceneTarget ?: return
        val shader = camShader ?: return

        st.updateTexImage()
        st.getTransformMatrix(stMatrix)
        // Stabilisasi dan rasio dihitung sekali di sini; preview dan encoder memakai hasil yang sama
        updateStab()
        updateAspect()

        // 1) Preview: kamera -> scene (stabilisasi + penajaman zoom), lalu tampil dengan bokeh + blur toolbar
        val fit = fitRect(viewW, viewH, previewShift)
        lastFit = fit
        target.bind()
        glClear(GL_COLOR_BUFFER_BIT)
        glViewport(fit[0], fit[1], fit[2], fit[3])
        drawCamera(shader, frameStabScale, stabRot, stabOffset, zoomSharpen(zoom))
        if (sampleFocus) {
            sampleFocusColor(fit)
            sampleFocus = false
        }
        presentToScreen(target.texture, blurPreview, viewW, viewH, fit, regions)

        // 2) Rekam: kirim frame yang sama ke encoder
        if (encoding) drawEncoderFrame(shader)
    }

    // ---------- Perekaman ----------

    /**
     * Dipanggil di GL thread (glView.queueEvent). Surface berasal dari MediaRecorder.
     * Mengembalikan pesan error, atau null jika berhasil.
     */
    fun startEncoder(recorderSurface: Surface, w: Int, h: Int): String? {
        encoderError = null
        val display = EGL14.eglGetCurrentDisplay()
        val ctx = EGL14.eglGetCurrentContext()
        if (display == EGL14.EGL_NO_DISPLAY || ctx == EGL14.EGL_NO_CONTEXT) {
            return reportError("Konteks EGL tidak aktif")
        }
        eglDisplay = display
        eglContext = ctx

        val config = chooseRecordableConfig(display)
            ?: return reportError("EGL config perekaman tidak tersedia (0x${hex(EGL14.eglGetError())})")
        val surf = EGL14.eglCreateWindowSurface(display, config, recorderSurface, intArrayOf(EGL14.EGL_NONE), 0)
        if (surf == null || surf == EGL14.EGL_NO_SURFACE) {
            return reportError("eglCreateWindowSurface gagal (0x${hex(EGL14.eglGetError())})")
        }
        encSurface = surf
        videoW = w
        videoH = h
        videoTarget?.release()
        videoTarget = GlUtil.RenderTarget(w, h)
        blurVideo?.release()
        blurVideo = RealtimeBlur().also {
            it.init()
            it.setSize(w, h)
        }
        encoding = true
        Log.i(TAG, "Encoder mulai ${w}x${h}")
        return null
    }

    /** Dipanggil di GL thread. Mengembalikan konteks ke surface preview. */
    fun stopEncoder() {
        encoding = false
        val display = eglDisplay ?: return
        val ctx = eglContext
        restorePreview()
        encSurface?.let { EGL14.eglDestroySurface(display, it) }
        encSurface = null
        videoTarget?.release()
        videoTarget = null
        blurVideo?.release()
        blurVideo = null
        Log.i(TAG, "Encoder berhenti")
    }

    private fun drawEncoderFrame(shader: GlUtil.Shader) {
        val display = eglDisplay ?: return
        val ctx = eglContext ?: return
        val enc = encSurface ?: return
        val vt = videoTarget ?: return
        val vb = blurVideo ?: return

        val fit = fitRect(videoW, videoH, 0f)
        vt.bind()
        glClear(GL_COLOR_BUFFER_BIT)
        glViewport(fit[0], fit[1], fit[2], fit[3])
        // Upscale (resolusi video lebih besar dari sumber) dan zoom diberi penajaman
        val upscale = if (max(videoW, videoH) > max(bufW, bufH)) 0.5f else 0f
        val sharpen = max(upscale, zoomSharpen(zoom))
        drawCamera(shader, frameStabScale, stabRot, stabOffset, sharpen)

        if (!EGL14.eglMakeCurrent(display, enc, enc, ctx)) {
            reportError("eglMakeCurrent ke encoder gagal (0x${hex(EGL14.eglGetError())})")
            restorePreview()
            return
        }
        presentToScreen(vt.texture, vb, videoW, videoH, fit, emptyList())
        EGLExt.eglPresentationTimeANDROID(display, enc, System.nanoTime())
        if (!EGL14.eglSwapBuffers(display, enc)) {
            reportError("eglSwapBuffers ke encoder gagal (0x${hex(EGL14.eglGetError())})")
        }
        restorePreview()
    }

    private fun restorePreview() {
        val display = eglDisplay ?: return
        val preview = previewEglSurface ?: EGL14.EGL_NO_SURFACE
        EGL14.eglMakeCurrent(display, preview, preview, eglContext)
    }

    private fun reportError(msg: String): String {
        if (encoderError == null) {
            encoderError = msg
            Log.e(TAG, msg)
        }
        return msg
    }

    private fun hex(v: Int): String = Integer.toHexString(v)

    /**
     * Ambil EGL config yang sama dengan surface yang sedang aktif (preview).
     * Context dan surface berasal dari config ini, jadi surface encoder pasti kompatibel.
     */
    private fun chooseRecordableConfig(display: EGLDisplay): android.opengl.EGLConfig? {
        val current = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val idValue = IntArray(1)
        if (!EGL14.eglQuerySurface(display, current, EGL14.EGL_CONFIG_ID, idValue, 0)) return null
        val attribs = intArrayOf(EGL14.EGL_CONFIG_ID, idValue[0], EGL14.EGL_NONE)
        val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
        val num = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, num, 0) || num[0] == 0) return null
        return configs[0]
    }

    // ---------- Pipeline ----------

    /**
     * Gambar kamera ke scene. Viewport sudah diset pemanggil ke area konten.
     */
    private fun drawCamera(
        shader: GlUtil.Shader,
        stabScale: Float,
        stabRotM: FloatArray,
        stabOff: FloatArray,
        sharpen: Float
    ) {
        // Koreksi rotasi layar saja, karena ST sudah memuat rotasi sensor.
        // Kamera belakang: -displayDegrees, kamera depan: +displayDegrees.
        val theta = Math.toRadians((if (mirror) displayDegrees else -displayDegrees).toDouble())
        val c = cos(theta).toFloat()
        val s = sin(theta).toFloat()
        rotMatrix[0] = c
        rotMatrix[1] = s
        rotMatrix[2] = -s
        rotMatrix[3] = c

        shader.use()
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        glUniformMatrix4fv(shader.loc("uSTMatrix"), 1, false, stMatrix, 0)
        glUniformMatrix2fv(shader.loc("uRot"), 1, false, rotMatrix, 0)
        glUniform1f(shader.loc("uMirror"), if (mirror) 1f else 0f)
        glUniform1i(shader.loc("uMode"), filterMode)
        glUniform1i(shader.loc("uTexture"), 0)
        glUniformMatrix2fv(shader.loc("uStabRot"), 1, false, stabRotM, 0)
        glUniform2f(shader.loc("uStabOffset"), stabOff[0], stabOff[1])
        glUniform1f(shader.loc("uStabScale"), stabScale)
        glUniform2f(shader.loc("uCrop"), cropX, cropY)
        glUniform2f(shader.loc("uTexel"), 1f / bufW, 1f / bufH)
        glUniform1f(shader.loc("uSharpen"), sharpen)
        GlUtil.drawFullQuad(shader.aPosition, shader.aTexCoord)
    }

    /**
     * Hitung parameter stabilisasi untuk frame ini (sekali per render GL).
     * Sudut koreksi dari giroskop diubah menjadi fraksi lebar/tinggi frame
     * memakai sudut pandang efektif setelah zoom.
     */
    private fun updateStab() {
        val now = System.nanoTime()
        val dt = if (lastStabNs == 0L) 1f / 30f else ((now - lastStabNs) * 1e-9f).coerceIn(0.001f, 0.1f)
        lastStabNs = now

        val s = stabilizer
        // Dengan OIS, getaran sudah ditangani lensa; koreksi digital dimatikan kecuali DIGITAL_WITH_OIS
        if (!stabEnabled || s == null || !s.available || (hasOis && !DIGITAL_WITH_OIS)) {
            stabRot[0] = 1f; stabRot[1] = 0f; stabRot[2] = 0f; stabRot[3] = 1f
            stabOffset[0] = 0f; stabOffset[1] = 0f
            frameStabScale = 1f
            return
        }

        val total = totalRotation(sensorOrientation, displayDegrees, mirror)
        val rotated = total == 90 || total == 270
        val z = max(1f, zoom)
        // Saat konten diputar, lebar konten sesuai tinggi sensor
        val fovX = effectiveFov(if (rotated) fovSensorH else fovSensorW, z)
        val fovY = effectiveFov(if (rotated) fovSensorW else fovSensorH, z)

        val c = s.correction(dt, displayDegrees, mirror) // [geser X, geser Y, roll] dalam radian
        stabOffset[0] = (c[0] / fovX).coerceIn(-STAB_MAX, STAB_MAX)
        stabOffset[1] = (c[1] / fovY).coerceIn(-STAB_MAX, STAB_MAX)
        val cr = cos(c[2].toDouble()).toFloat()
        val sr = sin(c[2].toDouble()).toFloat()
        stabRot[0] = cr; stabRot[1] = sr; stabRot[2] = -sr; stabRot[3] = cr
        frameStabScale = STAB_SCALE
    }

    /** Rasio tampilan tujuan, sudah memperhitungkan orientasi (potret = dibalik). */
    private fun displayTargetAspect(): Float = if (isContentPortrait()) 1f / targetAspect else targetAspect

    /** Rasio foto (sudah berorientasi) untuk crop di MainActivity. */
    fun photoAspect(): Float = displayTargetAspect()

    /** Rasio konten buffer kamera setelah rotasi layar. */
    private fun contentBufAspect(): Float {
        val total = totalRotation(sensorOrientation, displayDegrees, mirror)
        val rotated = total == 90 || total == 270
        return if (rotated) bufH.toFloat() / bufW else bufW.toFloat() / bufH
    }

    /**
     * Rasio tampilan mengejar target tiap frame, lalu buffer kamera di-crop ke rasio itu.
     * Kamera tidak dibuka ulang, jadi pergantian rasio tetap halus.
     */
    private fun updateAspect() {
        val target = displayTargetAspect()
        val now = System.nanoTime()
        val dt = if (lastAspectNs == 0L) 1f / 30f else ((now - lastAspectNs) * 1e-9f).coerceIn(0.001f, 0.1f)
        lastAspectNs = now
        if (curAspect <= 0f) curAspect = target
        val diff = target - curAspect
        if (abs(diff) > 0.0005f) {
            curAspect += diff * (1f - exp(-dt / ASPECT_TAU))
            glView.requestRender() // terus render selama animasi berjalan
        } else {
            curAspect = target
        }
        val contentBuf = contentBufAspect()
        if (curAspect < contentBuf) {
            cropX = curAspect / contentBuf
            cropY = 1f
        } else {
            cropX = 1f
            cropY = contentBuf / curAspect
        }
    }

    /** Sudut pandang efektif setelah zoom digital: 2 * atan(tan(fov/2) / zoom). */
    private fun effectiveFov(fov: Float, z: Float): Float = 2f * atan(tan(fov / 2f) / z)

    /**
     * Tampilkan scene ke framebuffer aktif: bokeh (jika aktif) lalu blur toolbar.
     * Scene sudah memuat letterbox, jadi pemetaan koordinat langsung (identitas).
     */
    private fun presentToScreen(
        sceneTex: Int,
        blurObj: RealtimeBlur,
        w: Int,
        h: Int,
        fit: IntArray,
        regs: List<BlurRegion>
    ) {
        val needBlur = bokehEnabled || regs.isNotEmpty()
        val blurTex = if (needBlur) blurObj.blurScene(sceneTex) else 0

        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, w, h)
        glDisable(GL_BLEND)

        val useBokeh = bokehEnabled && blurTex != 0
        drawBokeh(sceneTex, if (blurTex != 0) blurTex else sceneTex, w, h, fit, if (useBokeh) 1f else 0f)

        if (regs.isNotEmpty()) blurObj.drawRegions(regs)
    }

    private fun drawBokeh(sceneTex: Int, blurTex: Int, w: Int, h: Int, fit: IntArray, strength: Float) {
        val sh = bokehShader ?: return
        sh.use()
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sceneTex)
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, blurTex)
        glUniform1i(sh.loc("uSharp"), 0)
        glUniform1i(sh.loc("uBlur"), 1)
        // Fokus dalam koordinat tekstur scene
        glUniform2f(
            sh.loc("uFocus"),
            (fit[0] + focusX * fit[2]) / w,
            (fit[1] + focusY * fit[3]) / h
        )
        // Skala agar jarak dihitung dalam satuan tinggi konten
        glUniform2f(sh.loc("uScale"), w.toFloat() / fit[3], h.toFloat() / fit[3])
        glUniform1f(sh.loc("uStrength"), strength)
        glUniform3f(sh.loc("uFocusColor"), focusColor[0], focusColor[1], focusColor[2])
        glUniform1f(sh.loc("uFade"), fade)
        GlUtil.drawFullQuad(sh.aPosition, sh.aTexCoord)
        glActiveTexture(GL_TEXTURE0)
    }

    /** Baca warna scene di sekitar titik fokus (9x9 piksel). Harus dipanggil saat scene FBO aktif. */
    private fun sampleFocusColor(fit: IntArray) {
        val px = (fit[0] + focusX * fit[2]).roundToInt().coerceIn(4, viewW - 5)
        val py = (fit[1] + focusY * fit[3]).roundToInt().coerceIn(4, viewH - 5)
        val buf = ByteBuffer.allocateDirect(9 * 9 * 4).order(ByteOrder.nativeOrder())
        glReadPixels(px - 4, py - 4, 9, 9, GL_RGBA, GL_UNSIGNED_BYTE, buf)
        var r = 0L
        var g = 0L
        var b = 0L
        for (i in 0 until 81) {
            r += buf.get(i * 4).toInt() and 0xFF
            g += buf.get(i * 4 + 1).toInt() and 0xFF
            b += buf.get(i * 4 + 2).toInt() and 0xFF
        }
        focusColor[0] = r / 81f / 255f
        focusColor[1] = g / 81f / 255f
        focusColor[2] = b / 81f / 255f
    }

    /**
     * Area konten (fit) di dalam tujuan berukuran dstW x dstH, letterbox,
     * lalu digeser ke atas sebesar [shift] dari tinggi.
     */
    private fun fitRect(dstW: Int, dstH: Int, shift: Float): IntArray {
        // Rasio tampilan yang sedang dianimasikan (sudah berupa hasil crop buffer)
        val aspect = if (curAspect > 0f) curAspect else displayTargetAspect()

        val w: Int
        val h: Int
        if (dstW.toFloat() / dstH > aspect) {
            h = dstH
            w = (dstH * aspect).roundToInt()
        } else {
            w = dstW
            h = (dstW / aspect).roundToInt()
        }
        val x = (dstW - w) / 2
        val y = ((dstH - h) / 2 + dstH * shift).roundToInt().coerceIn(0, dstH - h)
        return intArrayOf(x, y, w, h)
    }

    companion object {
        /**
         * Total rotasi (searah jarum jam) dari buffer kamera ke tampilan,
         * sama dengan rumus resmi Camera2 untuk orientasi preview dan foto.
         */
        fun totalRotation(sensor: Int, display: Int, front: Boolean): Int =
            if (front) (sensor + display) % 360 else (sensor - display + 360) % 360

        /**
         * Kekuatan penajaman untuk zoom: 0 di 1x, naik ke 0.6 agar tidak terlalu bergerigi.
         * Dipakai di preview, video, dan foto supaya hasil zoom tampak lebih tajam.
         */
        fun zoomSharpen(zoom: Float): Float = ((zoom - 1f) * 0.2f).coerceIn(0f, 0.6f)

        private val VS_PASS = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTex;
            void main() {
                gl_Position = aPosition;
                vTex = aTexCoord;
            }
        """.trimIndent()

        private const val STAB_SCALE = 1.15f
        private const val STAB_MAX = 0.06f

        /** Konstanta waktu animasi rasio (detik). */
        private const val ASPECT_TAU = 0.12f

        /** Ubah ke true jika ingin koreksi digital tetap jalan bersama OIS (bisa tumpang tindih). */
        const val DIGITAL_WITH_OIS = false

        private val VS_CAMERA = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            uniform mat4 uSTMatrix;
            uniform mat2 uRot;
            uniform float uMirror;
            uniform mat2 uStabRot;
            uniform vec2 uStabOffset;
            uniform float uStabScale;
            uniform vec2 uCrop;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vec2 q = aTexCoord;
                if (uMirror > 0.5) q.x = 1.0 - q.x;
                q = uRot * (q - 0.5) + 0.5;
                q = (q - 0.5) * uCrop + 0.5;
                q = uStabRot * ((q - 0.5) / uStabScale) + 0.5 + uStabOffset;
                vTexCoord = (uSTMatrix * vec4(q, 0.0, 1.0)).xy;
            }
        """.trimIndent()

        private val FS_CAMERA = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            uniform samplerExternalOES uTexture;
            uniform int uMode;
            uniform vec2 uTexel;
            uniform float uSharpen;
            void main() {
                vec3 col = texture2D(uTexture, vTexCoord).rgb;
                if (uSharpen > 0.0) {
                    vec3 n = texture2D(uTexture, vTexCoord + vec2(uTexel.x, 0.0)).rgb
                           + texture2D(uTexture, vTexCoord - vec2(uTexel.x, 0.0)).rgb
                           + texture2D(uTexture, vTexCoord + vec2(0.0, uTexel.y)).rgb
                           + texture2D(uTexture, vTexCoord - vec2(0.0, uTexel.y)).rgb;
                    col = col + (col - n * 0.25) * uSharpen;
                }
                col *= 255.0;
                if (uMode == 1) {
                    col = vec3(dot(col, vec3(0.299, 0.587, 0.114)));
                } else if (uMode == 2) {
                    col += vec3(22.0, 6.0, -18.0);
                } else if (uMode == 3) {
                    col = (col - 128.0) * 1.35 + 128.0;
                }
                gl_FragColor = vec4(clamp(col / 255.0, 0.0, 1.0), 1.0);
            }
        """.trimIndent()

        /**
         * Bokeh: area dekat titik fokus tetap tajam, makin jauh makin buram.
         * Ini falloff radial, bukan depth map.
         */
        private val FS_BOKEH = """
            precision highp float;
            varying vec2 vTex;
            uniform sampler2D uSharp;
            uniform sampler2D uBlur;
            uniform vec2 uFocus;
            uniform vec2 uScale;
            uniform vec3 uFocusColor;
            uniform float uStrength;
            uniform float uFade;
            void main() {
                vec4 sharp = texture2D(uSharp, vTex);
                vec4 blurred = texture2D(uBlur, vTex);
                vec2 d = (vTex - uFocus) * uScale;
                float r = length(d);
                // Objek yang warnanya mirip titik fokus dan dekat dengannya tetap tajam
                float spatial = 1.0 - smoothstep(0.10, 0.55, r);
                float colorDiff = distance(sharp.rgb, uFocusColor);
                float colorSim = 1.0 - smoothstep(0.10, 0.28, colorDiff);
                float subject = max(colorSim * spatial, 1.0 - smoothstep(0.04, 0.16, r));
                float mask = (1.0 - subject) * uStrength;
                gl_FragColor = vec4(mix(sharp.rgb, blurred.rgb, mask) * uFade, 1.0);
            }
        """.trimIndent()
    }
}
