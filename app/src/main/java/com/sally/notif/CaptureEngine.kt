package com.sally.notif

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max

/**
 * Capture layar realtime (Android 10+) untuk blur di belakang popup dan panel.
 *
 * - Layar ditangkap lewat MediaProjection, diperkecil SCALE kali oleh sistem (hemat CPU).
 * - Setiap frame di-blur di C++ pada worker thread, lalu hasilnya dikirim ke main thread.
 * - Capture hanya memproses frame saat ada view yang butuh (retain/release), supaya hemat baterai.
 */
object CaptureEngine {

    private const val SCALE = 6
    private const val RADIUS = 5
    private const val PASSES = 3
    private const val MIN_INTERVAL_MS = 66L // sekitar 15 fps

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val free = ConcurrentLinkedQueue<Bitmap>()

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null

    @Volatile
    var latest: Bitmap? = null
        private set

    @Volatile
    private var users = 0
    private var lastFrame = 0L

    val isRunning: Boolean
        get() = projection != null

    /** Dipanggil main thread. */
    fun start(context: Context, mp: MediaProjection) {
        stop()
        val dm = context.resources.displayMetrics
        val w = max(1, dm.widthPixels / SCALE)
        val h = max(1, dm.heightPixels / SCALE)

        val ht = HandlerThread("sally-capture", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        thread = ht
        val worker = Handler(ht.looper)

        val ir = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        ir.setOnImageAvailableListener({ onImage(it, worker) }, worker)
        reader = ir

        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                main.post { stop() }
            }
        }, main)

        projection = mp
        display = mp.createVirtualDisplay(
            "sally-blur",
            w,
            h,
            max(1, dm.densityDpi / SCALE),
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            ir.surface,
            null,
            worker
        )
        listeners.forEach { it() }
    }

    /** Dipanggil main thread. Aman dipanggil berkali-kali. */
    fun stop() {
        val mp = projection ?: return
        projection = null
        try { display?.release() } catch (e: Exception) { }
        display = null
        try { reader?.close() } catch (e: Exception) { }
        reader = null
        thread?.quitSafely()
        thread = null
        try { mp.stop() } catch (e: Exception) { }
        latest = null
        free.clear()
        listeners.forEach { it() }
    }

    fun retain() {
        users++
    }

    fun release() {
        if (users > 0) users--
    }

    fun addListener(l: () -> Unit) {
        listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    private fun onImage(ir: ImageReader, worker: Handler) {
        val img = try { ir.acquireLatestImage() } catch (e: Exception) { null } ?: return
        try {
            val now = SystemClock.uptimeMillis()
            if (users <= 0 || now - lastFrame < MIN_INTERVAL_MS) return
            lastFrame = now

            val plane = img.planes[0]
            if (plane.pixelStride != 4) return
            val w = img.width
            val h = img.height
            val dst = obtain(w, h)
            NativeBlur.blurFrame(plane.buffer, w, h, plane.rowStride, dst, RADIUS, PASSES)
            main.post { publish(dst) }
        } catch (e: Exception) {
            // Frame ini dilewati; frame berikutnya akan dicoba lagi.
        } finally {
            img.close()
        }
    }

    private fun obtain(w: Int, h: Int): Bitmap {
        while (true) {
            val b = free.poll() ?: break
            if (!b.isRecycled && b.width == w && b.height == h) return b
            b.recycle()
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    }

    private fun publish(b: Bitmap) {
        if (projection == null) {
            b.recycle()
            return
        }
        val old = latest
        latest = b
        if (old != null && old !== b) free.add(old)
        listeners.forEach { it() }
    }
}
