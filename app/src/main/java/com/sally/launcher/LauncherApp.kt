package com.sally.launcher

import android.app.Application

class LauncherApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Preload di level proses, jadi data sudah siap sebelum activity dibuat
        AppCache.start(this)
        WallpaperCache.start(this)
    }
}
