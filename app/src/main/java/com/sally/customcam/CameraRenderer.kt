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
import com.sally.blurkit.BlurRegion
import com.sally.blurkit.GlUtil
import com.sally.blurkit.RealtimeBlur
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TAG = "SallyCam"

/**
 * Renderer preview & perekaman:
 *  - Frame kamera difilter realtime di GLSL.
 *  - Rasio tampilan dianimasikan dan buffer kamera di-crop ke rasio itu (tanpa buka ulang kamera).
 *  - Zoom digital mendapat penajaman supaya hasil tidak terlalu burik.
 *  - Toolbar diberi efek blur kaca (blurkit).
 *  - Saat merekam, frame yang sama dikirim ke Surface encoder (MediaRecorder) lewat EGL surface kedua.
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

    /** Zoom digital saat ini (1 = tanpa zoom). */
    @Volatile var zoom: Float = 1f

    /** Rasio tujuan (landscape, w/h) dari pilihan pengguna. */
    @Volatile var targetAspect: Float = 4f / 3f

    /** Kecerahan keseluruhan, dipakai untuk transisi. */
    @Volatile var fade: Float = 1f

    /** Dipanggil sekali pada frame kamera pertama setelah [awaitFrame]. Dipanggil dari thread listener. */
    @Volatile var onFirstFrame: (() -> Unit)? = null
    @Volatile private var framePending = false

    /** Geser preview ke atas, fraksi dari tinggi view. */
    @Volatile var previewShift: Float = 0.05f

    /** Area preview (x, y, w, h) dalam pixel GL, dipakai untuk memetakan sentuhan. */
    @Volatile var lastFit: IntArray = intArrayOf(0, 0, 1, 1)

    @Volatile private var bufW = 1280
    @Volatile private var bufH = 720
    @Volatile private var sensorOrientation = 90
    @Volatile private var mirror = false
    @Volatile private var encoding = false

    @Volatile var surface: Surface? = null
        private set

    private var blurPreview = RealtimeBlur()
    private var camShader: GlUtil.Shader? = null
    private var presentShader: GlUtil.Shader? = null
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

    // Animasi rasio: rasio tampilan mengejar target, buffer kamera di-crop ke rasio itu
    private var curAspect = 0f
    private var lastAspectNs = 0L
    private var cropX = 1f
    private var cropY = 1f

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

    /** Rasio foto (sudah berorientasi) untuk crop di MainActivity. */
    fun photoAspect(): Float = displayTargetAspect()

    /** Tandai bahwa frame kamera berikutnya adalah frame pertama setelah kamera dibuka ulang. */
    fun awaitFrame() {
        framePending = true
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Konteks GL baru: semua objek GL lama sudah tidak valid
        blurPreview = RealtimeBlur().also { it.init() }
        videoTarget = null
        encSurface = null
        encoding = false
        camShader = GlUtil.Shader(VS_CAMERA, FS_CAMERA)
        presentShader = GlUtil.Shader(VS_PASS, FS_PRESENT)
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
        updateAspect()

        // Preview: kamera -> scene, lalu tampil ke layar dengan blur toolbar
        val fit = fitRect(viewW, viewH, previewShift)
        lastFit = fit
        target.bind()
        glClear(GL_COLOR_BUFFER_BIT)
        glViewport(fit[0], fit[1], fit[2], fit[3])
        drawCamera(shader, zoomSharpen(zoom))
        presentToScreen(target.texture, viewW, viewH, regions)

        // Rekam: kirim frame yang sama ke encoder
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
        encoding = true
        Log.i(TAG, "Encoder mulai ${w}x${h}")
        return null
    }

    /** Dipanggil di GL thread. Mengembalikan konteks ke surface preview. */
    fun stopEncoder() {
        encoding = false
        val display = eglDisplay ?: return
        restorePreview()
        encSurface?.let { EGL14.eglDestroySurface(display, it) }
        encSurface = null
        videoTarget?.release()
        videoTarget = null
        Log.i(TAG, "Encoder berhenti")
    }

    private fun drawEncoderFrame(shader: GlUtil.Shader) {
        val display = eglDisplay ?: return
        val ctx = eglContext ?: return
        val enc = encSurface ?: return
        val vt = videoTarget ?: return

        val fit = fitRect(videoW, videoH, 0f)
        vt.bind()
        glClear(GL_COLOR_BUFFER_BIT)
        glViewport(fit[0], fit[1], fit[2], fit[3])
        drawCamera(shader, zoomSharpen(zoom))

        if (!EGL14.eglMakeCurrent(display, enc, enc, ctx)) {
            reportError("eglMakeCurrent ke encoder gagal (0x${hex(EGL14.eglGetError())})")
            restorePreview()
            return
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, videoW, videoH)
        glDisable(GL_BLEND)
        drawPresent(vt.texture)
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

    /** Gambar kamera ke framebuffer aktif. Viewport sudah diset pemanggil ke area konten. */
    private fun drawCamera(shader: GlUtil.Shader, sharpen: Float) {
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
        glUniform2f(shader.loc("uCrop"), cropX, cropY)
        glUniform2f(shader.loc("uTexel"), 1f / bufW, 1f / bufH)
        glUniform1f(shader.loc("uSharpen"), sharpen)
        GlUtil.drawFullQuad(shader.aPosition, shader.aTexCoord)
    }

    /**
     * Tampilkan scene ke framebuffer aktif, lalu blur toolbar di atasnya.
     * Scene sudah memuat letterbox, jadi pemetaan koordinat langsung (identitas).
     */
    private fun presentToScreen(sceneTex: Int, w: Int, h: Int, regs: List<BlurRegion>) {
        if (regs.isNotEmpty()) blurPreview.blurScene(sceneTex)

        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, w, h)
        glDisable(GL_BLEND)
        drawPresent(sceneTex)

        if (regs.isNotEmpty()) blurPreview.drawRegions(regs)
    }

    /** Gambar tekstur ke viewport aktif dengan kecerahan [fade]. */
    private fun drawPresent(tex: Int) {
        val sh = presentShader ?: return
        sh.use()
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, tex)
        glUniform1i(sh.loc("uTex"), 0)
        glUniform1f(sh.loc("uFade"), fade)
        GlUtil.drawFullQuad(sh.aPosition, sh.aTexCoord)
    }

    /** Rasio tampilan tujuan, sudah memperhitungkan orientasi (potret = dibalik). */
    private fun displayTargetAspect(): Float = if (isContentPortrait()) 1f / targetAspect else targetAspect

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

        /** Konstanta waktu animasi rasio (detik). */
        private const val ASPECT_TAU = 0.12f

        private val VS_PASS = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTex;
            void main() {
                gl_Position = aPosition;
                vTex = aTexCoord;
            }
        """.trimIndent()

        private val VS_CAMERA = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            uniform mat4 uSTMatrix;
            uniform mat2 uRot;
            uniform float uMirror;
            uniform vec2 uCrop;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vec2 q = aTexCoord;
                if (uMirror > 0.5) q.x = 1.0 - q.x;
                q = uRot * (q - 0.5) + 0.5;
                q = (q - 0.5) * uCrop + 0.5;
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

        /** Menampilkan tekstur ke layar dengan kecerahan transisi. */
        private val FS_PRESENT = """
            precision mediump float;
            varying vec2 vTex;
            uniform sampler2D uTex;
            uniform float uFade;
            void main() {
                gl_FragColor = vec4(texture2D(uTex, vTex).rgb * uFade, 1.0);
            }
        """.trimIndent()
    }
}
