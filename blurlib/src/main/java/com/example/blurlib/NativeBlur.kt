package com.example.blurlib

import android.graphics.Bitmap

object NativeBlur {

    init {
        System.loadLibrary("blurnative")
    }

    /** Box blur di memory. Bitmap harus ARGB_8888. */
    @JvmStatic
    external fun blurInPlace(bitmap: Bitmap, radius: Int, passes: Int)

    /**
     * Versi CPU dari efek liquid glass, untuk Android 10-12 yang belum punya AGSL.
     * Radius, edge, dan refraction dalam px bitmap (bukan px layar).
     */
    @JvmStatic
    external fun liquidInPlace(
        bitmap: Bitmap,
        radius: Float,
        edge: Float,
        refraction: Float,
        lightX: Float,
        lightY: Float
    )
}
