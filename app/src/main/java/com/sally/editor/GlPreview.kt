package com.sally.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** Nilai efek per klip, dalam urutan EffectKind. Nilai netral jika efek tidak dipakai. */
fun effectArray(clip: Clip?): FloatArray = FloatArray(EffectKind.entries.size) { i ->
    val kind = EffectKind.entries[i]
    clip?.effects?.get(kind) ?: kind.neutral
}

class VideoGlView(context: Context, private val onSurface: (Surface) -> Unit) : GLSurfaceView(context) {

    val renderer: VideoRenderer = VideoRenderer(
        onFrame = { requestRender() },
        onSurfaceReady = { surface -> post { onSurface(surface) } }
    )

    init {
        setEGLContextClientVersion(2)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }
}

class VideoRenderer(
    private val onFrame: () -> Unit,
    private val onSurfaceReady: (Surface) -> Unit
) : GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {

    @Volatile var active: Boolean = false
    @Volatile var imageMode: Boolean = false
    @Volatile var image: Bitmap? = null
    @Volatile var videoW: Float = 16f
    @Volatile var videoH: Float = 9f
    @Volatile var params: FloatArray = effectArray(null)

    private var viewW = 1
    private var viewH = 1
    private var oesTex = 0
    private var imgTex = 0
    private var uploaded: Bitmap? = null
    private var texture: SurfaceTexture? = null
    private var videoProg: GlProgram? = null
    private var imageProg: GlProgram? = null
    private val stMatrix = FloatArray(16)
    private val vertices: FloatBuffer = ByteBuffer.allocateDirect(QUAD.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(QUAD)
        .also { it.position(0) }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        oesTex = makeTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        imgTex = makeTexture(GLES20.GL_TEXTURE_2D)
        uploaded = null
        videoProg = GlProgram(buildProgram(VERTEX_SHADER, fragmentShader(true)))
        imageProg = GlProgram(buildProgram(VERTEX_SHADER, fragmentShader(false)))

        val st = SurfaceTexture(oesTex)
        st.setOnFrameAvailableListener(this)
        texture = st
        onSurfaceReady(Surface(st))
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewW = maxOf(width, 1)
        viewH = maxOf(height, 1)
        GLES20.glViewport(0, 0, viewW, viewH)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (!active) return

        val prog: GlProgram
        val matrix: FloatArray
        if (imageMode) {
            val img = image ?: return
            prog = imageProg ?: return
            if (img !== uploaded) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, imgTex)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, img, 0)
                uploaded = img
            }
            GLES20.glUseProgram(prog.id)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, imgTex)
            matrix = IMAGE_MATRIX
        } else {
            val st = texture ?: return
            prog = videoProg ?: return
            st.updateTexImage()
            st.getTransformMatrix(stMatrix)
            GLES20.glUseProgram(prog.id)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
            matrix = stMatrix
        }

        GLES20.glUniform1i(prog.uTex, 0)
        GLES20.glUniformMatrix4fv(prog.uMatrix, 1, false, matrix, 0)

        // Letterbox: sesuaikan skala quad agar aspect media tidak gepeng
        val mediaAspect = videoW / videoH
        val viewAspect = viewW.toFloat() / viewH.toFloat()
        val sx: Float
        val sy: Float
        if (mediaAspect > viewAspect) {
            sx = 1f
            sy = viewAspect / mediaAspect
        } else {
            sx = mediaAspect / viewAspect
            sy = 1f
        }
        GLES20.glUniform2f(prog.uScale, sx, sy)
        GLES20.glUniform2f(prog.uTexel, 1f / videoW, 1f / videoH)

        val p = params
        for (i in prog.uEffects.indices) {
            GLES20.glUniform1f(prog.uEffects[i], p[i])
        }

        vertices.position(0)
        GLES20.glVertexAttribPointer(prog.aPos, 2, GLES20.GL_FLOAT, false, 16, vertices)
        GLES20.glEnableVertexAttribArray(prog.aPos)
        vertices.position(2)
        GLES20.glVertexAttribPointer(prog.aTex, 2, GLES20.GL_FLOAT, false, 16, vertices)
        GLES20.glEnableVertexAttribArray(prog.aTex)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    override fun onFrameAvailable(surfaceTexture: SurfaceTexture?) {
        onFrame()
    }

    private fun makeTexture(target: Int): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(target, ids[0])
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return ids[0]
    }
}

/** Handle uniform/attribute dari satu program shader. */
internal class GlProgram(val id: Int) {
    val aPos = GLES20.glGetAttribLocation(id, "aPosition")
    val aTex = GLES20.glGetAttribLocation(id, "aTexCoord")
    val uMatrix = GLES20.glGetUniformLocation(id, "uSTMatrix")
    val uScale = GLES20.glGetUniformLocation(id, "uScale")
    val uTexel = GLES20.glGetUniformLocation(id, "uTexel")
    val uTex = GLES20.glGetUniformLocation(id, "uTexture")
    val uEffects = IntArray(UNIFORM_NAMES.size) { GLES20.glGetUniformLocation(id, UNIFORM_NAMES[it]) }
}

internal fun buildProgram(vertex: String, fragment: String): Int {
    val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertex)
    val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragment)
    val prog = GLES20.glCreateProgram()
    GLES20.glAttachShader(prog, vs)
    GLES20.glAttachShader(prog, fs)
    GLES20.glLinkProgram(prog)
    return prog
}

internal fun compileShader(type: Int, src: String): Int {
    val shader = GLES20.glCreateShader(type)
    GLES20.glShaderSource(shader, src)
    GLES20.glCompileShader(shader)
    val status = IntArray(1)
    GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
    if (status[0] == 0) Log.e("Sally", "Shader error: " + GLES20.glGetShaderInfoLog(shader))
    return shader
}

internal fun fragmentShader(oes: Boolean): String {
    val header = if (oes) {
        "#extension GL_OES_EGL_image_external : require\nprecision mediump float;\nuniform samplerExternalOES uTexture;\n"
    } else {
        "precision mediump float;\nuniform sampler2D uTexture;\n"
    }
    return header + FRAGMENT_BODY
}

// x, y, u, v
internal val QUAD = floatArrayOf(
    -1f, -1f, 0f, 0f,
     1f, -1f, 1f, 0f,
    -1f,  1f, 0f, 1f,
     1f,  1f, 1f, 1f
)

// Gambar diupload dengan baris pertama di atas, jadi V dibalik
internal val IMAGE_MATRIX = floatArrayOf(
    1f, 0f, 0f, 0f,
    0f, -1f, 0f, 0f,
    0f, 0f, 1f, 0f,
    0f, 1f, 0f, 1f
)

// Urutan harus sama dengan urutan EffectKind
internal val UNIFORM_NAMES = listOf(
    "uBrightness", "uContrast", "uSaturation", "uWarmth",
    "uVignette", "uGrayscale", "uInvert", "uBlur"
)

internal const val VERTEX_SHADER = """
attribute vec4 aPosition;
attribute vec4 aTexCoord;
uniform mat4 uSTMatrix;
uniform vec2 uScale;
varying vec2 vTex;
void main() {
    gl_Position = vec4(aPosition.xy * uScale, 0.0, 1.0);
    vTex = (uSTMatrix * aTexCoord).xy;
}
"""

// Library efek custom: blur 5x5 gaussian, warna, vignette, grayscale, invers.
internal const val FRAGMENT_BODY = """
varying vec2 vTex;
uniform float uBrightness;
uniform float uContrast;
uniform float uSaturation;
uniform float uWarmth;
uniform float uVignette;
uniform float uGrayscale;
uniform float uInvert;
uniform float uBlur;
uniform vec2 uTexel;

vec3 sampleScene(vec2 uv) {
    if (uBlur <= 0.0) {
        return texture2D(uTexture, uv).rgb;
    }
    vec3 acc = vec3(0.0);
    float wsum = 0.0;
    float spread = uBlur * 0.5;
    for (int i = -2; i <= 2; i++) {
        for (int j = -2; j <= 2; j++) {
            float fi = float(i);
            float fj = float(j);
            float w = exp(-(fi * fi + fj * fj) / 4.0);
            acc += texture2D(uTexture, uv + vec2(fi, fj) * uTexel * spread).rgb * w;
            wsum += w;
        }
    }
    return acc / wsum;
}

void main() {
    vec3 rgb = sampleScene(vTex);
    rgb = (rgb - 0.5) * uContrast + 0.5 + uBrightness;
    float luma = dot(rgb, vec3(0.299, 0.587, 0.114));
    rgb = mix(vec3(luma), rgb, uSaturation);
    rgb += vec3(uWarmth * 0.12, 0.0, -uWarmth * 0.12);
    float gray = dot(rgb, vec3(0.299, 0.587, 0.114));
    rgb = mix(rgb, vec3(gray), uGrayscale);
    rgb = mix(rgb, vec3(1.0) - rgb, uInvert);
    float d = distance(vTex, vec2(0.5)) * 1.41;
    rgb *= 1.0 - uVignette * smoothstep(0.35, 1.0, d);
    gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), 1.0);
}
"""
