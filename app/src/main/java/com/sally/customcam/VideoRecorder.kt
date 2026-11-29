package com.sally.customcam

import android.content.ContentValues
import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.Surface

/**
 * Pembungkus MediaRecorder. Sumber video berupa Surface, jadi frame hasil
 * OpenGL (filter + bokeh) masuk ke encoder H.264, dan audio dari mikrofon (AAC).
 */
class VideoRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var uri: Uri? = null
    private var pfd: ParcelFileDescriptor? = null

    /** Menyiapkan perekam. Mengembalikan Surface input video, atau null jika gagal. */
    fun prepare(width: Int, height: Int, withAudio: Boolean): Surface? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "SallyCam_VID_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/SallyCam")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val newUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        uri = newUri
        val descriptor = resolver.openFileDescriptor(newUri, "rw") ?: run {
            cancel()
            return null
        }
        pfd = descriptor

        val rec = MediaRecorder()
        try {
            if (withAudio) rec.setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
            rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setOutputFile(descriptor.fileDescriptor)
            rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            rec.setVideoEncodingBitRate(12_000_000)
            rec.setVideoFrameRate(30)
            rec.setVideoSize(width, height)
            if (withAudio) {
                rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                rec.setAudioEncodingBitRate(128_000)
                rec.setAudioSamplingRate(44_100)
                rec.setAudioChannels(1)
            }
            rec.prepare()
        } catch (e: Exception) {
            rec.release()
            cancel()
            return null
        }
        recorder = rec
        return rec.surface
    }

    fun start() {
        recorder?.start()
    }

    /** Hentikan dan simpan. Mengembalikan false jika rekaman gagal (mis. terlalu singkat). */
    fun stop(): Boolean {
        val rec = recorder ?: return false
        var ok = true
        try {
            rec.stop()
        } catch (e: RuntimeException) {
            ok = false
        }
        rec.release()
        recorder = null
        closeDescriptor()

        val target = uri ?: return false
        uri = null
        val resolver = context.contentResolver
        if (ok) {
            val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            resolver.update(target, values, null, null)
        } else {
            resolver.delete(target, null, null)
        }
        return ok
    }

    /** Batalkan dan hapus berkas yang sedang dibuat. */
    fun cancel() {
        recorder?.let {
            try {
                it.release()
            } catch (e: Exception) {
            }
        }
        recorder = null
        closeDescriptor()
        uri?.let { context.contentResolver.delete(it, null, null) }
        uri = null
    }

    private fun closeDescriptor() {
        try {
            pfd?.close()
        } catch (e: Exception) {
        }
        pfd = null
    }
}
