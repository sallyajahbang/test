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
     * Terapkan penajaman (untuk zoom) lalu filter warna pada foto.
     *
     * @param sharpen kekuatan penajaman (0..1)
     * @return 0 jika sukses, nilai negatif jika gagal.
     */
    external fun processStill(bitmap: Bitmap, mode: Int, intensity: Float, sharpen: Float): Int
}
