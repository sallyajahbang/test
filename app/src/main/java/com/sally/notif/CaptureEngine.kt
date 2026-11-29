package com.sally.notif

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max

/**
 * Pipeline blur realtime Sally, sama dengan BlurView di VaultLauncher:
 *  1. MediaProjection mengirim layar yang sudah diperkecil SCALE kali ke ImageReader.
 *  2. Worker thread menjalankan box blur di C++ (NativeBlur.blurFrame).
 *  3. Android 13+ dan liquid aktif: AGSL menggambar efek di GPU (GlassView).
 *     Android 10-12 dan liquid aktif: liquidInPlace di C++ dijalankan per area kaca.
 * Frame hanya diproses kalau ada GlassView yang terpasang, jadi hemat baterai.
 */
object CaptureEngine {

    const val SCALE = 6
    private const val RADIUS = 6
    private const val PASSES = 3
    private const val MIN_INTERVAL_MS = 66L // sekitar 15 fps
    private const val LIGHT_X = -0.5f
    private const val LIGHT_Y = -0.866f
    private val cpuLiquid = Build.VERSION.SDK_INT < 33

    private val main = Handler(Looper.getMainLooper())
    private val targets = CopyOnWriteArrayList<GlassView>()
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    @Volatile private var running = false
    private var lastFrame = 0L

    val isRunning: Boolean
        get() = running

    /** Dipanggil dari main thread. */
    fun start(context: Context, mp: MediaProjection) {
        stop()
        val dm = context.resources.displayMetrics
        val w = max(1, dm.widthPixels / SCALE)
        val h = max(1, dm.heightPixels / SCALE)

        val ht = HandlerThread("sally-capture", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        thread = ht
        val worker = Handler(ht.looper)

        val ir = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        ir.setOnImageAvailableListener({ onImage(it) }, worker)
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
        running = true
    }

    /** Dipanggil dari main thread. Aman dipanggil berkali-kali. */
    fun stop() {
        val mp = projection ?: return
        projection = null
        running = false
        try { display?.release() } catch (e: Exception) { }
        display = null
        try { reader?.close() } catch (e: Exception) { }
        reader = null
        thread?.quitSafely()
        thread = null
        try { mp.stop() } catch (e: Exception) { }
        targets.forEach { it.onFrame(null, Rect(), null) }
    }

    fun register(v: GlassView) {
        if (!targets.contains(v)) targets.add(v)
    }

    fun unregister(v: GlassView) {
        targets.remove(v)
    }

    private fun onImage(ir: ImageReader) {
        val img = try { ir.acquireLatestImage() } catch (e: Exception) { null } ?: return
        try {
            val now = SystemClock.uptimeMillis()
            if (!running || targets.isEmpty() || now - lastFrame < MIN_INTERVAL_MS) return
            lastFrame = now

            val plane = img.planes[0]
            if (plane.pixelStride != 4) return
            val w = img.width
            val h = img.height

            val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            NativeBlur.blurFrame(plane.buffer, w, h, plane.rowStride, full, RADIUS, PASSES)

            val jobs = ArrayList<Job>(targets.size)
            for (v in targets) {
                val r = v.screenRect
                val src = Rect(
                    r.left / SCALE,
                    r.top / SCALE,
                    (r.right + SCALE - 1) / SCALE,
                    (r.bottom + SCALE - 1) / SCALE
                )
                if (!src.intersect(0, 0, w, h)) continue
                val cpu = if (cpuLiquid && v.liquid) cropLiquid(full, src, v) else null
                jobs.add(Job(v, src, cpu))
            }
            if (jobs.isEmpty()) return
            main.post { publish(jobs, full) }
        } catch (e: Exception) {
            // Frame ini dilewati; frame berikutnya dicoba lagi.
        } finally {
            img.close()
        }
    }

    private fun cropLiquid(full: Bitmap, src: Rect, v: GlassView): Bitmap? = try {
        Bitmap.createBitmap(full, src.left, src.top, src.width(), src.height()).also {
            NativeBlur.liquidInPlace(
                it,
                v.cornerRadius / SCALE,
                v.edgeWidth / SCALE,
                v.refraction / SCALE,
                LIGHT_X,
                LIGHT_Y
            )
        }
    } catch (e: Exception) {
        null
    }

    private fun publish(jobs: List<Job>, full: Bitmap) {
        for (j in jobs) {
            if (!running || !targets.contains(j.view)) {
                j.cpu?.recycle()
                continue
            }
            j.view.onFrame(full, j.src, j.cpu)
        }
    }

    private class Job(val view: GlassView, val src: Rect, val cpu: Bitmap?)
}
