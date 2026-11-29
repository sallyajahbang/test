package com.example.vaultlauncher

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** Menyimpan dan memuat wallpaper. Semua fungsi di sini wajib dipanggil dari background thread. */
object WallpaperStore {

    private const val FILE_NAME = "wallpaper.jpg"

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    fun hasCustom(context: Context): Boolean = file(context).exists()

    /** Salin gambar pilihan user ke penyimpanan app, supaya tetap bisa dibaca setelah restart. */
    fun importFrom(context: Context, uri: Uri): Boolean {
        val input = context.contentResolver.openInputStream(uri) ?: return false
        input.use { src -> file(context).outputStream().use { src.copyTo(it) } }
        return true
    }

    /** Decode dengan sampling supaya tidak melebihi [maxSide] (hemat memori). */
    fun decodeCustom(context: Context, maxSide: Int): Bitmap? {
        val path = file(context).path
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val largest = max(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (largest / (sample * 2) >= maxSide) sample *= 2

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeFile(path, opts)
    }

    /** Wallpaper sistem, diperkecil ke [maxSide]. */
    fun decodeSystem(context: Context, maxSide: Int): Bitmap? {
        val drawable = try {
            WallpaperManager.getInstance(context).drawable
        } catch (e: SecurityException) {
            null
        } ?: return null

        val srcW = max(1, drawable.intrinsicWidth)
        val srcH = max(1, drawable.intrinsicHeight)
        val scale = min(1f, maxSide.toFloat() / max(srcW, srcH))
        val w = max(1, (srcW * scale).toInt())
        val h = max(1, (srcH * scale).toInt())

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
        drawable.setBounds(0, 0, w, h)
        drawable.draw(Canvas(bmp))
        return bmp
    }
}
