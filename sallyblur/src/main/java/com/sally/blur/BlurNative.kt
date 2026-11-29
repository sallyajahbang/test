package com.sally.blur

/** Jembatan JNI ke sally_blur.cpp. Hanya dipakai di dalam library. */
internal object BlurNative {
    init { System.loadLibrary("sallyblur") }

    /** Dipanggil di GL thread. Mengembalikan id texture OES untuk kamera. */
    external fun nativeInit(): Int

    /** Id texture 2D untuk gambar latar. */
    external fun nativeImageTexture(): Int

    /** params: [surfW, surfH, srcW, srcH, ratioW, ratioH, radius, passes, tint, rectCount, imageMode] */
    external fun nativeDraw(texMatrix: FloatArray, params: FloatArray, rects: FloatArray)
}
