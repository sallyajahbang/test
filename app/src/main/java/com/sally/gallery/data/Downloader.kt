package com.sally.gallery.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.sally.gallery.net.Network
import okhttp3.Request
import java.io.File
import java.io.InputStream

/** Status tombol download di layar Lihat. */
sealed interface DownloadState {
    data object Idle : DownloadState
    data object Working : DownloadState
    data class Saved(val location: String) : DownloadState
    data class Failed(val message: String) : DownloadState
}

/**
 * Menyimpan media asli ke penyimpanan perangkat.
 * - Android 10 ke atas: Downloads/SallyGallery lewat MediaStore, tanpa izin tambahan.
 * - Android 8 dan 9: folder khusus app di penyimpanan eksternal, juga tanpa izin tambahan.
 * Unduhan memakai Network.client, jadi tetap lewat DNS-over-HTTPS.
 */
object Downloader {
    private const val FOLDER = "SallyGallery"

    /** Dipanggil dari background thread. Hasilnya lokasi file yang bisa ditampilkan ke user. */
    fun save(context: Context, post: Post): Result<String> = runCatching {
        val ext = post.mediaUrl.substringBefore('?').substringAfterLast('.', "")
            .lowercase()
            .ifEmpty { if (post.type == MediaType.VIDEO) "mp4" else "jpg" }
        val name = "sally_${post.id}.$ext"
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if (post.type == MediaType.VIDEO) "video/mp4" else "image/jpeg"

        val request = Request.Builder()
            .url(post.mediaUrl)
            .header("User-Agent", "SallyGallery/0.1")
            .build()

        Network.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ApiException("Download failed: HTTP ${response.code}")
            val body = response.body ?: throw ApiException("Download failed: empty response")
            body.byteStream().use { input ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    saveWithMediaStore(context, name, mime, input)
                } else {
                    saveToAppFolder(context, name, input)
                }
            }
        }
    }

    private fun saveWithMediaStore(context: Context, name: String, mime: String, input: InputStream): String {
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
            val copied = resolver.openOutputStream(uri)?.use { out -> input.copyTo(out) }
                ?: throw ApiException("Could not open file for writing")
            if (copied <= 0L) throw ApiException("Download produced an empty file")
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

    private fun saveToAppFolder(context: Context, name: String, input: InputStream): String {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        val dir = File(base, FOLDER).apply { mkdirs() }
        val file = File(dir, name)
        file.outputStream().use { out -> input.copyTo(out) }
        return file.absolutePath
    }
}
