package com.sally.customcam

import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.view.Surface
import com.sally.blurkit.BlurRegion
import com.sally.blurkit.GlUtil
import com.sally.blurkit.RealtimeBlur
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Renderer preview kamera:
 *  - Frame kamera (OES texture) difilter realtime di GLSL.
 *  - Ditampilkan letterbox sesuai aspect hasil rotasi (sensor + rotasi layar).
 *  - Toolbar diberi blur realtime lewat [RealtimeBlur].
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

    /** Rotasi layar saat ini: 0, 90, 180, atau 270 (searah jarum jam). */
    @Volatile var displayDegrees: Int = 0

    @Volatile private var bufW = 1280
    @Volatile private var bufH = 720
    @Volatile private var sensorOrientation = 90
    @Volatile private var mirror = false

    @Volatile var surface: Surface? = null
        private set

    private var blur = RealtimeBlur()
    private var camShader: GlUtil.Shader? = null
    private var oesTex = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var sceneTarget: GlUtil.RenderTarget? = null
    private var viewW = 0
    private var viewH = 0
    private val stMatrix = FloatArray(16)
    private val rotMatrix = floatArrayOf(1f, 0f, 0f, 1f)

    /** Dipanggil dari UI thread sebelum kamera dibuka. */
    fun configure(width: Int, height: Int, orientation: Int, front: Boolean) {
        bufW = width
        bufH = height
        sensorOrientation = orientation
        mirror = front
        surfaceTexture?.setDefaultBufferSize(width, height)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Konteks GL baru: semua objek GL lama sudah tidak valid
        blur = RealtimeBlur().also { it.init() }
        camShader = GlUtil.Shader(VS_CAMERA, FS_CAMERA)
        oesTex = GlUtil.createOesTexture()
        sceneTarget = null

        surface?.release()
        surfaceTexture?.release()
        val st = SurfaceTexture(oesTex).apply {
            setDefaultBufferSize(bufW, bufH)
            setOnFrameAvailableListener { glView.requestRender() }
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
        blur.setSize(width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val st = surfaceTexture ?: return
        val target = sceneTarget ?: return
        val shader = camShader ?: return

        st.updateTexImage()
        st.getTransformMatrix(stMatrix)

        // 1) Frame kamera -> FBO, di-fit ke viewport sesuai aspect hasil rotasi
        target.bind()
        glClear(GL_COLOR_BUFFER_BIT)
        val fit = fitViewport()
        glViewport(fit[0], fit[1], fit[2], fit[3])
        drawCamera(shader)

        // 2) Tampilkan ke layar + blur realtime untuk toolbar
        blur.render(target.texture, regions)
    }

    /** Area (x, y, w, h) di dalam view yang sesuai aspect, dengan letterbox. */
    private fun fitViewport(): IntArray {
        val total = totalRotation(sensorOrientation, displayDegrees, mirror)
        val rotated = total == 90 || total == 270
        val contentW = if (rotated) bufH else bufW
        val contentH = if (rotated) bufW else bufH
        val contentAspect = contentW.toFloat() / contentH
        val viewAspect = viewW.toFloat() / viewH

        val w: Int
        val h: Int
        if (viewAspect > contentAspect) {
            h = viewH
            w = (viewH * contentAspect).roundToInt()
        } else {
            w = viewW
            h = (viewW / contentAspect).roundToInt()
        }
        return intArrayOf((viewW - w) / 2, (viewH - h) / 2, w, h)
    }

    private fun drawCamera(shader: GlUtil.Shader) {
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
        GlUtil.drawFullQuad(shader.aPosition, shader.aTexCoord)
    }

    companion object {
        /**
         * Total rotasi (searah jarum jam) dari buffer kamera ke tampilan,
         * sama dengan rumus resmi Camera2 untuk orientasi preview dan foto.
         */
        fun totalRotation(sensor: Int, display: Int, front: Boolean): Int =
            if (front) (sensor + display) % 360 else (sensor - display + 360) % 360

        private val VS_CAMERA = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            uniform mat4 uSTMatrix;
            uniform mat2 uRot;
            uniform float uMirror;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vec2 q = aTexCoord;
                if (uMirror > 0.5) q.x = 1.0 - q.x;
                q = uRot * (q - 0.5) + 0.5;
                vTexCoord = (uSTMatrix * vec4(q, 0.0, 1.0)).xy;
            }
        """.trimIndent()

        private val FS_CAMERA = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            uniform samplerExternalOES uTexture;
            uniform int uMode;
            void main() {
                vec3 col = texture2D(uTexture, vTexCoord).rgb * 255.0;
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
    }
}
