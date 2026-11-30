package com.sally.editor

import android.graphics.Bitmap

object NativeEngine {
    init { System.loadLibrary("sally_native") }

    external fun createTimeline(): Long
    external fun destroyTimeline(handle: Long)
    external fun addClip(handle: Long, durationMs: Long)
    external fun splitAt(handle: Long, atMs: Long): Boolean
    external fun removeClip(handle: Long, index: Int)
    external fun totalDuration(handle: Long): Long
    external fun clipCount(handle: Long): Int
    external fun applyAdjustments(bitmap: Bitmap, brightness: Float, contrast: Float): Int
}

/** Pembungkus RAII untuk timeline native. */
class Timeline : AutoCloseable {
    private val handle = NativeEngine.createTimeline()

    fun addClip(durationMs: Long) = NativeEngine.addClip(handle, durationMs)
    fun splitAt(ms: Long): Boolean = NativeEngine.splitAt(handle, ms)
    fun removeClip(index: Int) = NativeEngine.removeClip(handle, index)
    val totalMs: Long get() = NativeEngine.totalDuration(handle)
    val count: Int get() = NativeEngine.clipCount(handle)

    override fun close() = NativeEngine.destroyTimeline(handle)
}
