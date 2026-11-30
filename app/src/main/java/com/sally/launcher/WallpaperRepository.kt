package com.sally.launcher

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Wallpaper sistem yang di-cache di memori. Null berarti belum tersedia,
 * dan UI akan memakai background gradient sebagai cadangan.
 */
object WallpaperCache {
    private val _wallpaper = MutableStateFlow<ImageBitmap?>(null)
    val wallpaper: StateFlow<ImageBitmap?> = _wallpaper.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var started = false

    fun start(context: Context) {
        if (started) return
        started = true

        val app = context.applicationContext
        refresh(app)

        ContextCompat.registerReceiver(
            app,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    refresh(context.applicationContext)
                }
            },
            IntentFilter(Intent.ACTION_WALLPAPER_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )
    }

    fun refresh(context: Context) {
        scope.launch {
            _wallpaper.value = runCatching {
                val metrics = context.resources.displayMetrics
                WallpaperManager.getInstance(context).drawable
                    ?.toBitmap(metrics.widthPixels / 2, metrics.heightPixels / 2)
                    ?.asImageBitmap()
            }.getOrNull()
        }
    }
}
