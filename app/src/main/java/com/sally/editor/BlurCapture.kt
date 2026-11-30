package com.sally.editor

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.Window
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Ambil layar lalu blur dengan library C++. */
object BlurCapture {
    private val main = Handler(Looper.getMainLooper())

    /** Blur [src] dengan downscale [factor]. Panggil dari thread latar. */
    fun blurredCopy(src: Bitmap, factor: Int, radius: Int): Bitmap? {
        val dw = (src.width / factor).coerceAtLeast(2)
        val dh = (src.height / factor).coerceAtLeast(2)
        val dst = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888)
        return if (BlurNative.blurDownscaled(src, dst, radius, 3) == 0) dst else null
    }

    /** Salin seluruh window (PixelCopy) lalu blur. Hasil dikirim di main thread. */
    fun captureWindow(window: Window, onResult: (Bitmap?) -> Unit) {
        val decor = window.decorView
        val w = decor.width
        val h = decor.height
        if (w <= 0 || h <= 0) {
            onResult(null)
            return
        }
        val src = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        PixelCopy.request(window, src, { result ->
            if (result == PixelCopy.SUCCESS) {
                Thread {
                    val out = blurredCopy(src, 4, 4)
                    main.post { onResult(out) }
                }.start()
            } else {
                onResult(null)
            }
        }, main)
    }

    /** Salin isi SurfaceView (video preview) untuk ambient blur. */
    suspend fun captureSurface(view: SurfaceView): Bitmap? = suspendCancellableCoroutine { cont ->
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) {
            cont.resume(null)
            return@suspendCancellableCoroutine
        }
        val dst = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        PixelCopy.request(view, dst, { result ->
            cont.resume(if (result == PixelCopy.SUCCESS) dst else null)
        }, main)
    }
}
