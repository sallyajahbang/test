package com.sally.editor

import android.graphics.Bitmap

/** Binding JNI ke library blur C++ (sally_native). */
object BlurNative {
    init {
        System.loadLibrary("sally_native")
    }

    /** Blur [src] (RGBA_8888) ke [dst] (RGBA_8888) dengan downscale otomatis sesuai ukuran dst. */
    external fun blurDownscaled(src: Bitmap, dst: Bitmap, radius: Int, passes: Int): Int
}
