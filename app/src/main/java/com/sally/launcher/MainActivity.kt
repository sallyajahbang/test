package com.sally.launcher

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sally.launcher.ui.LauncherRoot

class MainActivity : ComponentActivity() {

    // Naik setiap kali tombol Home ditekan saat launcher sudah terbuka
    private var homeTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val apps by AppCache.apps.collectAsStateWithLifecycle()
                val wallpaper by WallpaperCache.wallpaper.collectAsStateWithLifecycle()
                LauncherRoot(apps = apps, wallpaper = wallpaper, homeTick = homeTick)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homeTick++
    }
}
