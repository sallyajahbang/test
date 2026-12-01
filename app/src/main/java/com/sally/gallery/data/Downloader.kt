package com.sally.gallery.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream

/**
 * Memindahkan file yang sudah selesai diunduh ke folder Download yang bisa dilihat user.
 * - Android 10 ke atas: Downloads/SallyGallery lewat MediaStore, tanpa izin tambahan.
 * - Android 8 dan 9: folder khusus app di penyimpanan eksternal, juga tanpa izin tambahan.
 */
object Downloader {
    private const val FOLDER = "SallyGallery"

    /** Mengembalikan lokasi file hasil yang bisa ditampilkan ke user. */
    fun publish(context: Context, name: String, mime: String, source: File): String {
        if (source.length() <= 0L) throw ApiException("Download produced an empty file")
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            publishWithMediaStore(context, name, mime, source)
        } else {
            publishToAppFolder(context, name, source)
        }
    }

    private fun publishWithMediaStore(context: Context, name: String, mime: String, source: File): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER")
            // Pending sampai seluruh isi tertulis, supaya file setengah jadi tidak terlihat.
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw ApiException("Could not create file")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(source).use { input -> input.copyTo(out) }
            } ?: throw ApiException("Could not open file for writing")
            resolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null,
            )
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return "Downloads/$FOLDER/$name"
    }

    private fun publishToAppFolder(context: Context, name: String, source: File): String {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        val dir = File(base, FOLDER).apply { mkdirs() }
        val target = File(dir, name)
        FileInputStream(source).use { input ->
            target.outputStream().use { out -> input.copyTo(out) }
        }
        return target.absolutePath
    }
}
