package com.sally.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

private const val EGL_RECORDABLE_ANDROID = 0x3142
private const val TAG = "Sally"

/** Ukuran output render mengikuti aspect ratio proyek. */
fun outputSizeFor(aspect: AspectRatio): Pair<Int, Int> = when (aspect) {
    AspectRatio.LANDSCAPE_16_9 -> 1920 to 1080
    AspectRatio.PORTRAIT_9_16 -> 1080 to 1920
    AspectRatio.SQUARE_1_1 -> 1080 to 1080
    AspectRatio.PORTRAIT_4_5 -> 1080 to 1350
    AspectRatio.CINEMA_21_9 -> 2520 to 1080
}

/** Klip visual teratas (layer visible) di waktu t. Sama seperti logika preview. */
fun topVisualAt(p: Project, t: Long): Clip? {
    for (layer in p.layers) {
        if (!layer.visible) continue
        val c = layer.clips.find { t >= it.startMs && t < it.endMs && it.kind != MediaType.AUDIO }
        if (c != null) return c
    }
    return null
}

private fun scaleToMax(src: Bitmap, maxPx: Int): Bitmap {
    val s = maxOf(src.width, src.height).toFloat()
    if (s <= maxPx) return src
    val f = maxPx / s
    return Bitmap.createScaledBitmap(
        src,
        (src.width * f).toInt().coerceAtLeast(2),
        (src.height * f).toInt().coerceAtLeast(2),
        true
    )
}

/**
 * Render project ke MP4 secara offline: setiap frame diambil dari sumber,
 * digambar di GPU dengan shader efek yang sama dengan preview, lalu dienkode H.264.
 * Saat ini hanya video (tanpa mix audio).
 */
class ProjectExporter(private val context: Context) {
    @Volatile var cancelled = false

    fun export(project: Project, outFile: File, onProgress: (Float) -> Unit): Boolean {
        val (outW, outH) = outputSizeFor(project.aspect)
        val fps = project.fps
        val totalFrames = ((project.durationMs * fps + 999L) / 1000L).toInt().coerceAtLeast(1)
        val maxPx = maxOf(outW, outH)

        val format = MediaFormat.createVideoFormat("video/avc", outW, outH).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType("video/avc")
        val source = FrameSource(context, maxPx)
        var inputSurface: Surface? = null
        var egl: EglSetup? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var success = false

        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = encoder.createInputSurface()
            inputSurface = surface
            encoder.start()

            val mux = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux

            val e = EglSetup(surface)
            egl = e
            val drawer = FrameDrawer(outW, outH)
            val info = MediaCodec.BufferInfo()
            var track = -1

            // Ambil output encoder dan tulis ke muxer
            fun drain(endOfStream: Boolean) {
                if (endOfStream) encoder.signalEndOfInputStream()
                while (true) {
                    val idx = encoder.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
                    when {
                        idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return
                        idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            track = mux.addTrack(encoder.outputFormat)
                            mux.start()
                            muxerStarted = true
                        }
                        idx >= 0 -> {
                            val buf = encoder.getOutputBuffer(idx)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0
                            if (info.size > 0 && muxerStarted && buf != null) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                mux.writeSampleData(track, buf, info)
                            }
                            encoder.releaseOutputBuffer(idx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                        }
                    }
                }
            }

            for (f in 0 until totalFrames) {
                if (cancelled) break
                val t = f * 1000L / fps
                val clip = topVisualAt(project, t)
                val bmp = clip?.let { source.frameFor(it, t) }
                drawer.draw(bmp, effectArray(clip))
                e.setPresentationTime(f * 1_000_000_000L / fps)
                e.swap()
                drain(false)
                onProgress((f + 1).toFloat() / totalFrames)
            }

            if (!cancelled) {
                drain(true)
                success = muxerStarted
            }
        } catch (ex: Exception) {
            Log.e(TAG, "Render gagal", ex)
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            egl?.release()
            inputSurface?.release()
            source.release()
            if (!success) outFile.delete()
        }
        return success
    }
}

/** Setup EGL di atas permukaan input encoder. */
private class EglSetup(surface: Surface) {
    private val display: EGLDisplay
    private val context: EGLContext
    private val eglSurface: EGLSurface

    init {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val major = IntArray(1)
        val minor = IntArray(1)
        EGL14.eglInitialize(display, major, 0, minor, 0)

        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, numConfigs, 0)
        val config = configs[0] ?: throw IllegalStateException("EGL config tidak tersedia")

        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
        )
        eglSurface = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)
    }

    fun setPresentationTime(nanos: Long) {
        EGLExt.eglPresentationTimeANDROID(display, eglSurface, nanos)
    }

    fun swap() {
        EGL14.eglSwapBuffers(display, eglSurface)
    }

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, eglSurface)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglTerminate(display)
    }
}

/** Menggambar satu frame ke layar offscreen (encoder) memakai shader efek yang sama dengan preview. */
private class FrameDrawer(private val outW: Int, private val outH: Int) {
    private val prog = GlProgram(buildProgram(VERTEX_SHADER, fragmentShader(false)))
    private val tex: Int
    private var uploaded: Bitmap? = null
    private val vertices: FloatBuffer = ByteBuffer.allocateDirect(QUAD.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(QUAD)
        .also { it.position(0) }

    init {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        tex = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    fun draw(bmp: Bitmap?, fx: FloatArray) {
        GLES20.glViewport(0, 0, outW, outH)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (bmp == null) return

        GLES20.glUseProgram(prog.id)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        if (bmp !== uploaded) {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            uploaded = bmp
        }
        GLES20.glUniform1i(prog.uTex, 0)
        GLES20.glUniformMatrix4fv(prog.uMatrix, 1, false, IMAGE_MATRIX, 0)

        val mediaAspect = bmp.width.toFloat() / bmp.height.toFloat()
        val outAspect = outW.toFloat() / outH.toFloat()
        val sx: Float
        val sy: Float
        if (mediaAspect > outAspect) {
            sx = 1f
            sy = outAspect / mediaAspect
        } else {
            sx = mediaAspect / outAspect
            sy = 1f
        }
        GLES20.glUniform2f(prog.uScale, sx, sy)
        GLES20.glUniform2f(prog.uTexel, 1f / bmp.width, 1f / bmp.height)
        for (i in prog.uEffects.indices) {
            GLES20.glUniform1f(prog.uEffects[i], fx[i])
        }

        vertices.position(0)
        GLES20.glVertexAttribPointer(prog.aPos, 2, GLES20.GL_FLOAT, false, 16, vertices)
        GLES20.glEnableVertexAttribArray(prog.aPos)
        vertices.position(2)
        GLES20.glVertexAttribPointer(prog.aTex, 2, GLES20.GL_FLOAT, false, 16, vertices)
        GLES20.glEnableVertexAttribArray(prog.aTex)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
}

/** Ambil frame sumber untuk waktu tertentu. Video memakai MediaMetadataRetriever, gambar di-decode sekali. */
private class FrameSource(private val context: Context, private val maxPx: Int) {
    private var clipId: String? = null
    private var retriever: MediaMetadataRetriever? = null
    private var still: Bitmap? = null

    fun frameFor(clip: Clip, t: Long): Bitmap? {
        if (clip.id != clipId) {
            release()
            clipId = clip.id
            if (clip.kind == MediaType.IMAGE) {
                still = BitmapFactory.decodeFile(Uri.parse(clip.uri).path)?.let { scaleToMax(it, maxPx) }
            } else {
                val r = MediaMetadataRetriever()
                r.setDataSource(context, Uri.parse(clip.uri))
                retriever = r
            }
        }
        if (clip.kind == MediaType.IMAGE) return still
        val srcUs = (clip.inMs + (t - clip.startMs)) * 1000L
        val frame = retriever?.getFrameAtTime(srcUs, MediaMetadataRetriever.OPTION_CLOSEST) ?: return null
        return scaleToMax(frame, maxPx)
    }

    fun release() {
        runCatching { retriever?.release() }
        retriever = null
        still = null
        clipId = null
    }
}
