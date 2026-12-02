package com.sally.gallery

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.ContextCompat
import com.sally.gallery.kit.KitTheme
import com.sally.gallery.ui.AppNav

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KitTheme {
                // Android 13 ke atas butuh izin notifikasi untuk menampilkan progres unduhan.
                val askNotifications = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { }
                // Android 8 dan 9: izin penyimpanan supaya hasil download tampil di galeri.
                // Android 9 ke bawah tidak punya izin notifikasi, jadi kedua izin tidak pernah diminta bersamaan.
                val askStorage = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { }
                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) !=
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) {
                        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                        !com.sally.gallery.data.Downloader.hasLegacyStorageAccess(this@MainActivity)
                    ) {
                        askStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    }
                }
                AppNav()
            }
        }
    }
}
