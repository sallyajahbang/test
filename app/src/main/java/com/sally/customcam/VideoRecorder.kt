package com.sally.customcam

import android.content.ContentValues
import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import android.view.Surface

private const val REC_TAG = "SallyCam"

/**
 * Pembungkus MediaRecorder. Sumber video berupa Surface, jadi frame hasil
 * OpenGL (filter + bokeh) masuk ke encoder H.264, dan audio dari mikrofon (AAC).
 */
class VideoRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var uri: Uri? = null
    private var pfd: ParcelFileDescriptor? = null

    /** URI video yang berhasil disimpan (null jika belum / gagal). */
    var savedUri: Uri? = null
        private set

    /** Menyiapkan perekam. Mengembalikan Surface input video, atau null jika gagal. */
    fun prepare(width: Int, height: Int, withAudio: Boolean, bitrate: Int): Surface? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "SallyCam_VID_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/SallyCam")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val newUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        if (newUri == null) {
            Log.e(REC_TAG, "Gagal membuat entri MediaStore")
            return null
        }
        uri = newUri
        val descriptor = resolver.openFileDescriptor(newUri, "rw")
        if (descriptor == null) {
            Log.e(REC_TAG, "Gagal membuka file untuk video")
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
            rec.setVideoEncodingBitRate(bitrate)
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
            Log.e(REC_TAG, "MediaRecorder prepare gagal", e)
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

    /**
     * Hentikan dan simpan. Mengembalikan null jika berhasil,
     * atau pesan penyebab gagal.
     */
    fun stop(): String? {
        val rec = recorder ?: return "Perekam tidak aktif"
        var error: String? = null
        try {
            rec.stop()
        } catch (e: RuntimeException) {
            error = "MediaRecorder gagal berhenti: ${e.message ?: "tidak diketahui"}. " +
                "Biasanya karena rekaman terlalu singkat atau tidak ada frame video yang masuk."
            Log.e(REC_TAG, error, e)
        }
        rec.release()
        recorder = null
        closeDescriptor()

        val target = uri
        uri = null
        if (target == null) return error ?: "URI video tidak ditemukan"

        val resolver = context.contentResolver
        if (error == null) {
            val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            resolver.update(target, values, null, null)
            savedUri = target
        } else {
            resolver.delete(target, null, null)
        }
        return error
    }

    /** Batalkan dan hapus berkas yang sedang dibuat. */
    fun cancel() {
        recorder?.let {
            try {
                it.release()
            } catch (e: Exception) {
                Log.w(REC_TAG, "release gagal", e)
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
            Log.w(REC_TAG, "close descriptor gagal", e)
        }
        pfd = null
    }
}
