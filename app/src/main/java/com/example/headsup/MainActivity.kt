package com.example.headsup

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    companion object {
        init {
            System.loadLibrary("headsup")
        }
    }

    // Fungsi native (C++) yang diimplementasikan di native-lib.cpp
    external fun getNotificationTitle(): String
    external fun getNotificationBody(): String

    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }

        val title = TextView(this).apply {
            text = "Custom Notification Popup"
            textSize = 22f
            gravity = Gravity.CENTER
        }

        statusText = TextView(this).apply {
            textSize = 15f
            gravity = Gravity.CENTER
        }

        val btnListener = Button(this).apply {
            text = "1. Izinkan akses notifikasi"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }

        val btnOverlay = Button(this).apply {
            text = "2. Izinkan tampil di atas aplikasi"
            setOnClickListener {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }
        }

        val btnTest = Button(this).apply {
            text = "Tes popup"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(
                        this@MainActivity,
                        "Berikan izin tampil di atas aplikasi dulu",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    OverlayPopup.show(
                        applicationContext,
                        "HeadsUp",
                        getNotificationTitle(),
                        getNotificationBody(),
                        null
                    )
                }
            }
        }

        layout.addView(title)
        layout.addView(statusText)
        layout.addView(btnListener)
        layout.addView(btnOverlay)
        layout.addView(btnTest)
        setContentView(layout)
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun updateStatus() {
        val enabledListeners = Settings.Secure.getString(
            contentResolver,
            "enabled_notification_listeners"
        )
        val listenerOn = enabledListeners?.contains(packageName) == true
        val overlayOn = Settings.canDrawOverlays(this)

        statusText.text = "Akses notifikasi: ${if (listenerOn) "AKTIF" else "BELUM"}\n" +
                "Tampil di atas aplikasi: ${if (overlayOn) "AKTIF" else "BELUM"}"
    }
}
