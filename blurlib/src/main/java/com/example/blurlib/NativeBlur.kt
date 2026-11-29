package com.example.blurlib

import android.graphics.Bitmap

object NativeBlur {

    init {
        System.loadLibrary("blurnative")
    }

    /** Blur bitmap langsung di memory. Bitmap harus ARGB_8888. */
    @JvmStatic
    external fun blurInPlace(bitmap: Bitmap, radius: Int, passes: Int)
}
