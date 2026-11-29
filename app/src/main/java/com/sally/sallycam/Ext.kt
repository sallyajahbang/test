package com.sally.sallycam

import android.content.Context
import android.view.MotionEvent
import android.view.View

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

/** Animasi kecil saat ditekan, untuk semua tombol custom. */
fun View.pressScale(scale: Float = 0.92f) {
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN ->
                v.animate().scaleX(scale).scaleY(scale).setDuration(80).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
        }
        false // tetap teruskan event agar onClick jalan
    }
}
