package com.sally.blur

/** Jembatan JNI ke sally_blur.cpp. Hanya dipakai di dalam library. */
internal object BlurNative {
    init { System.loadLibrary("sallyblur") }

    /** Dipanggil di GL thread. Mengembalikan id texture OES untuk kamera. */
    external fun nativeInit(): Int

    /** params: [surfW, surfH, srcShort, srcLong, ratioW, ratioH, radius, passes, tint, rectCount] */
    external fun nativeDraw(texMatrix: FloatArray, params: FloatArray, rects: FloatArray)
}
