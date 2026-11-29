package com.sally.drive

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import com.sally.blur.BlurSurface
import com.sally.blur.BlurStyle

/** Latar gradasi untuk BlurSurface. Kaca di atasnya akan menampilkan blur dari sini. */
object Backdrop {
    private val bitmap: Bitmap by lazy { create() }

    fun apply(surface: BlurSurface, screenW: Int, screenH: Int) {
        surface.setSourceSize(bitmap.width, bitmap.height)
        surface.setAspect(screenW.toFloat(), screenH.toFloat())
        surface.setStyle(BlurStyle(radius = 1.5f, passes = 4, tint = 0.08f))
        surface.setBackgroundBitmap(bitmap)
    }

    private fun create(): Bitmap {
        val w = 720
        val h = 1280
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(0xFF1B1F3B.toInt(), 0xFF3A1C5C.toInt(), 0xFF0E4D5C.toInt()),
                null, Shader.TileMode.CLAMP,
            )
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        blob(c, w * 0.22f, h * 0.18f, 360f, 0xFFFF6B8A.toInt())
        blob(c, w * 0.85f, h * 0.42f, 320f, 0xFF4CC9F0.toInt())
        blob(c, w * 0.30f, h * 0.78f, 380f, 0xFFFFC145.toInt())
        blob(c, w * 0.80f, h * 0.95f, 300f, 0xFF7B61FF.toInt())
        return bmp
    }

    private fun blob(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        val p = Paint().apply {
            shader = RadialGradient(
                x, y, r,
                intArrayOf(color, color and 0x00FFFFFF),
                null, Shader.TileMode.CLAMP,
            )
        }
        c.drawCircle(x, y, r, p)
    }
}
