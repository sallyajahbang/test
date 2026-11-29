package com.sally.notif

import android.graphics.Bitmap
import java.nio.ByteBuffer

/** Jembatan ke libsallyblur.so (C++). */
object NativeBlur {

    init {
        System.loadLibrary("sallyblur")
    }

    /** Blur satu frame layar RGBA. [src] direct ByteBuffer, [dst] ARGB_8888 berukuran w x h. */
    @JvmStatic
    external fun blurFrame(
        src: ByteBuffer,
        w: Int,
        h: Int,
        srcStride: Int,
        dst: Bitmap,
        radius: Int,
        passes: Int
    )

    /** Liquid glass di CPU, dipakai di Android 10-12. */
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
