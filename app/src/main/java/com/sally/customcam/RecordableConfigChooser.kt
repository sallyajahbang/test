package com.sally.customcam

import android.opengl.GLSurfaceView
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay

/**
 * EGL config untuk GLSurfaceView yang sekaligus bisa dipakai untuk permukaan rekam
 * (EGL_RECORDABLE_ANDROID). Dengan config yang sama, context dan encoder selalu kompatibel,
 * sehingga eglMakeCurrent tidak gagal dengan EGL_BAD_MATCH.
 */
class RecordableConfigChooser : GLSurfaceView.EGLConfigChooser {

    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        val recordable = intArrayOf(
            EGL10.EGL_RED_SIZE, 8,
            EGL10.EGL_GREEN_SIZE, 8,
            EGL10.EGL_BLUE_SIZE, 8,
            EGL10.EGL_ALPHA_SIZE, 0,
            EGL10.EGL_DEPTH_SIZE, 0,
            EGL10.EGL_STENCIL_SIZE, 0,
            EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
            EGL10.EGL_SURFACE_TYPE, EGL10.EGL_WINDOW_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL10.EGL_NONE
        )
        pick(egl, display, recordable)?.let { return it }

        // Fallback bila perangkat tidak punya config recordable
        val plain = intArrayOf(
            EGL10.EGL_RED_SIZE, 8,
            EGL10.EGL_GREEN_SIZE, 8,
            EGL10.EGL_BLUE_SIZE, 8,
            EGL10.EGL_ALPHA_SIZE, 0,
            EGL10.EGL_DEPTH_SIZE, 0,
            EGL10.EGL_STENCIL_SIZE, 0,
            EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
            EGL10.EGL_SURFACE_TYPE, EGL10.EGL_WINDOW_BIT,
            EGL10.EGL_NONE
        )
        return pick(egl, display, plain) ?: throw IllegalStateException("Tidak ada EGL config yang tersedia")
    }

    private fun pick(egl: EGL10, display: EGLDisplay, attribs: IntArray): EGLConfig? {
        val num = IntArray(1)
        if (!egl.eglChooseConfig(display, attribs, null, 0, num) || num[0] == 0) return null
        val configs = arrayOfNulls<EGLConfig>(num[0])
        egl.eglChooseConfig(display, attribs, configs, num[0], num)
        return configs[0]
    }

    companion object {
        private const val EGL_OPENGL_ES2_BIT = 0x0004
        const val EGL_RECORDABLE_ANDROID = 0x3142
    }
}
