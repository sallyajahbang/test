package com.sally.gallery.data

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileInputStream

/**
 * Memindahkan file yang sudah selesai diunduh ke galeri HP.
 * Gambar masuk ke Pictures/SallyGallery, video ke Movies/SallyGallery.
 * - Android 10 ke atas: lewat MediaStore (koleksi Images dan Video), jadi langsung terindeks galeri.
 * - Android 8 dan 9: folder publik yang sama, dengan izin penyimpanan. Tanpa izin, file disimpan di folder
 *   khusus app dan tidak tampil di galeri.
 */
object Downloader {
    /** Nama folder di dalam Pictures dan Movies. Dipakai juga oleh layar Media. */
    const val FOLDER = "SallyGallery"

    /** Izin penyimpanan lama, hanya relevan di Android 8 dan 9. */
    fun hasLegacyStorageAccess(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    /** Mengembalikan lokasi file hasil yang bisa ditampilkan ke user. */
    fun publish(context: Context, name: String, mime: String, source: File): String {
        if (source.length() <= 0L) throw ApiException("Download produced an empty file")
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> publishWithMediaStore(context, name, mime, source)
            hasLegacyStorageAccess(context) -> publishToPublicFolder(context, name, mime, source)
            else -> publishToAppFolder(context, name, source)
        }
    }

    private fun isVideo(mime: String): Boolean = mime.startsWith("video/")

    private fun publishWithMediaStore(context: Context, name: String, mime: String, source: File): String {
        val video = isVideo(mime)
        val collection = if (video) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val relativePath = "${if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES}/$FOLDER"

        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            // Pending sampai seluruh isi tertulis, supaya file setengah jadi tidak terlihat di galeri.
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw ApiException("Could not create file")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(source).use { input -> input.copyTo(out) }
            } ?: throw ApiException("Could not open file for writing")
            resolver.update(
                uri,
                ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                null,
                null,
            )
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return "$relativePath/$name"
    }

    /** Android 8 dan 9: salin ke folder publik lalu minta pemindai media mengindeksnya. */
    @Suppress("DEPRECATION")
    private fun publishToPublicFolder(context: Context, name: String, mime: String, source: File): String {
        val type = if (isVideo(mime)) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val dir = File(Environment.getExternalStoragePublicDirectory(type), FOLDER).apply { mkdirs() }
        val target = File(dir, name)
        FileInputStream(source).use { input ->
            target.outputStream().use { out -> input.copyTo(out) }
        }
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mime), null)
        return target.absolutePath
    }

    /** Cadangan tanpa izin penyimpanan: file ada, tetapi tidak tampil di galeri. */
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
