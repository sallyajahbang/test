package com.sally.notif

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Menyalakan lagi service setelah HP hidup ulang atau app di-update. */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        KeepAliveService.start(context)
    }
}
