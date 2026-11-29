package com.sally.customcam

import android.graphics.Bitmap

/**
 * Wrapper JNI untuk pemrosesan gambar native (C++).
 * Bitmap harus ARGB_8888 dan mutable.
 */
object NativeFilter {
    const val MODE_NONE = 0
    const val MODE_GRAYSCALE = 1
    const val MODE_WARM = 2
    const val MODE_CONTRAST = 3

    init {
        System.loadLibrary("sallycam")
    }

    /**
     * Terapkan penajaman, filter warna, dan bokeh pada foto (urutannya sama dengan shader preview).
     *
     * @param focusU fokus horizontal (0..1, kiri ke kanan)
     * @param focusV fokus vertikal (0..1, atas ke bawah)
     * @param sharpen kekuatan penajaman (0..1)
     * @return 0 jika sukses, nilai negatif jika gagal.
     */
    external fun processStill(
        bitmap: Bitmap,
        mode: Int,
        intensity: Float,
        bokeh: Boolean,
        focusU: Float,
        focusV: Float,
        sharpen: Float
    ): Int
}
