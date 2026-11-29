package com.example.blurlib

import android.os.Handler
import android.os.HandlerThread
import android.os.Process

/** Satu thread background untuk semua proses blur, supaya main thread tidak terbebani. */
internal object BlurWorker {
    private val thread = HandlerThread("blur-worker", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    val handler = Handler(thread.looper)
}
