package com.sally.editor

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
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
    @Volatile var videoW: Float = 16f
    @Volatile var videoH: Float = 9f
    @Volatile var params: FloatArray = effectArray(null)

    private var viewW = 1
    private var viewH = 1
    private var texId = 0
    private var texture: SurfaceTexture? = null
    private var program = 0
    private var aPos = 0
    private var aTex = 0
    private var uTex = 0
    private var uMatrix = 0
    private var uScale = 0
    private val uEffects = IntArray(UNIFORM_NAMES.size)
    private val stMatrix = FloatArray(16)
    private val vertices: FloatBuffer = ByteBuffer.allocateDirect(QUAD.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(QUAD)
        .also { it.position(0) }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        texId = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        program = buildProgram()
        aPos = GLES20.glGetAttribLocation(program, "aPosition")
        aTex = GLES20.glGetAttribLocation(program, "aTexCoord")
        uMatrix = GLES20.glGetUniformLocation(program, "uSTMatrix")
        uScale = GLES20.glGetUniformLocation(program, "uScale")
        uTex = GLES20.glGetUniformLocation(program, "uTexture")
        for (i in uEffects.indices) {
            uEffects[i] = GLES20.glGetUniformLocation(program, UNIFORM_NAMES[i])
        }

        val st = SurfaceTexture(texId)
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

        val st = texture ?: return
        if (!active) return

        st.updateTexImage()
        st.getTransformMatrix(stMatrix)

        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES20.glUniform1i(uTex, 0)
        GLES20.glUniformMatrix4fv(uMatrix, 1, false, stMatrix, 0)

        // Letterbox: sesuaikan skala quad agar aspect video tidak gepeng
        val videoAspect = videoW / videoH
        val viewAspect = viewW.toFloat() / viewH.toFloat()
        val sx: Float
        val sy: Float
        if (videoAspect > viewAspect) {
            sx = 1f
            sy = viewAspect / videoAspect
        } else {
            sx = videoAspect / viewAspect
            sy = 1f
        }
        GLES20.glUniform2f(uScale, sx, sy)

        val p = params
        for (i in uEffects.indices) {
            GLES20.glUniform1f(uEffects[i], p[i])
        }

        vertices.position(0)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, vertices)
        GLES20.glEnableVertexAttribArray(aPos)
        vertices.position(2)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, vertices)
        GLES20.glEnableVertexAttribArray(aTex)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    override fun onFrameAvailable(surfaceTexture: SurfaceTexture?) {
        onFrame()
    }

    private fun buildProgram(): Int {
        val vs = compile(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        return prog
    }

    private fun compile(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) Log.e("Sally", "Shader error: " + GLES20.glGetShaderInfoLog(shader))
        return shader
    }

    companion object {
        // x, y, u, v
        private val QUAD = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        )

        private val UNIFORM_NAMES = listOf(
            "uBrightness", "uContrast", "uSaturation", "uWarmth",
            "uVignette", "uGrayscale", "uInvert"
        )

        private const val VERTEX_SHADER = """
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

        private const val FRAGMENT_SHADER = """#extension GL_OES_EGL_image_external : require
precision mediump float;
varying vec2 vTex;
uniform samplerExternalOES uTexture;
uniform float uBrightness;
uniform float uContrast;
uniform float uSaturation;
uniform float uWarmth;
uniform float uVignette;
uniform float uGrayscale;
uniform float uInvert;
void main() {
    vec3 rgb = texture2D(uTexture, vTex).rgb;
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
    }
}
