package com.sally.blurkit

import android.opengl.GLES11Ext
import android.opengl.GLES20.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** Helper OpenGL ES 2.0 untuk library blurkit. */
object GlUtil {

    private val QUAD_POS: FloatBuffer = toFloatBuffer(
        floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    )
    private val QUAD_TEX: FloatBuffer = toFloatBuffer(
        floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
    )

    private fun toFloatBuffer(data: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }

    /** Gambar quad layar penuh. Viewport menentukan area yang benar-benar terisi. */
    fun drawFullQuad(aPosition: Int, aTexCoord: Int) {
        glEnableVertexAttribArray(aPosition)
        glVertexAttribPointer(aPosition, 2, GL_FLOAT, false, 0, QUAD_POS)
        glEnableVertexAttribArray(aTexCoord)
        glVertexAttribPointer(aTexCoord, 2, GL_FLOAT, false, 0, QUAD_TEX)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        glDisableVertexAttribArray(aPosition)
        glDisableVertexAttribArray(aTexCoord)
    }

    fun compileShader(type: Int, source: String): Int {
        val shader = glCreateShader(type)
        glShaderSource(shader, source)
        glCompileShader(shader)
        val status = IntArray(1)
        glGetShaderiv(shader, GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = glGetShaderInfoLog(shader)
            glDeleteShader(shader)
            throw RuntimeException("Gagal compile shader: $log")
        }
        return shader
    }

    fun createProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GL_FRAGMENT_SHADER, fragmentSrc)
        val program = glCreateProgram()
        glAttachShader(program, vs)
        glAttachShader(program, fs)
        glLinkProgram(program)
        val status = IntArray(1)
        glGetProgramiv(program, GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = glGetProgramInfoLog(program)
            glDeleteProgram(program)
            throw RuntimeException("Gagal link program: $log")
        }
        glDeleteShader(vs)
        glDeleteShader(fs)
        return program
    }

    fun createTexture2D(width: Int, height: Int): Int {
        val ids = IntArray(1)
        glGenTextures(1, ids, 0)
        glBindTexture(GL_TEXTURE_2D, ids[0])
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
        return ids[0]
    }

    /** Texture external (OES) untuk frame dari kamera / SurfaceTexture. */
    fun createOesTexture(): Int {
        val ids = IntArray(1)
        glGenTextures(1, ids, 0)
        glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ids[0])
        glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    /** Wrapper program shader dengan lookup attribute yang sudah di-cache. */
    class Shader(vertexSrc: String, fragmentSrc: String) {
        val program: Int = GlUtil.createProgram(vertexSrc, fragmentSrc)
        val aPosition: Int = glGetAttribLocation(program, "aPosition")
        val aTexCoord: Int = glGetAttribLocation(program, "aTexCoord")

        fun use() = glUseProgram(program)
        fun loc(name: String): Int = glGetUniformLocation(program, name)
    }

    /** Framebuffer off-screen dengan satu texture RGBA. */
    class RenderTarget(val width: Int, val height: Int) {
        val texture: Int = GlUtil.createTexture2D(width, height)
        private val fbo: Int

        init {
            val ids = IntArray(1)
            glGenFramebuffers(1, ids, 0)
            fbo = ids[0]
            glBindFramebuffer(GL_FRAMEBUFFER, fbo)
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0)
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
        }

        fun bind() {
            glBindFramebuffer(GL_FRAMEBUFFER, fbo)
            glViewport(0, 0, width, height)
        }

        fun release() {
            glDeleteFramebuffers(1, intArrayOf(fbo), 0)
            glDeleteTextures(1, intArrayOf(texture), 0)
        }
    }
}
