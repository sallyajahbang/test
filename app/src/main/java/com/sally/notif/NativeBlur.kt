package com.sally.notif

import android.graphics.Bitmap
import java.nio.ByteBuffer

/** Jembatan ke libsallyblur.so (C++). */
object NativeBlur {

    init {
        System.loadLibrary("sallyblur")
    }

    /**
     * Blur satu frame layar RGBA dan tulis hasilnya ke [dst].
     * [src] harus direct ByteBuffer, [srcStride] dalam byte, [dst] ARGB_8888 dengan ukuran w x h.
     */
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
}
