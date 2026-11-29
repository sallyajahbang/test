package com.sally.notif

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat

/** Setup Sally: izin yang dibutuhkan, aktivasi blur realtime, dan tes popup. */
class MainActivity : ComponentActivity() {

    private lateinit var status: TextView

    private val askNotifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refreshStatus() }

    private val captureConsent =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val data = res.data
            if (res.resultCode == Activity.RESULT_OK && data != null) {
                KeepAliveService.startWithProjection(this, res.resultCode, data)
            } else {
                toast("Blur realtime dibatalkan")
            }
            refreshStatus()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Overlays.init(this)
        KeepAliveService.start(this)
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        Overlays.showTrigger()
    }

    private fun buildUi(): ScrollView {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(20), d(40), d(20), d(20))
        }
        col.addView(TextView(this).apply {
            text = "Sally"
            textSize = 26f
            setTextColor(Color.BLACK)
        })
        status = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.DKGRAY)
            setPadding(0, d(12), 0, 0)
        }
        col.addView(status)

        button(col, "1. Izinkan akses notifikasi") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        button(col, "2. Izinkan tampil di atas aplikasi") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        button(col, "3. Izinkan notifikasi (Android 13+)") {
            if (Build.VERSION.SDK_INT >= 33) askNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        button(col, "4. Matikan optimasi baterai") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        button(col, "5. Aktifkan blur realtime (izinkan layar)") {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            captureConsent.launch(mpm.createScreenCaptureIntent())
        }
        button(col, "6. Mulai layanan sekarang") {
            KeepAliveService.start(this)
            Overlays.showTrigger()
        }
        button(col, "Tes popup") {
            if (!Overlays.canDraw()) {
                toast("Izinkan tampil di atas aplikasi dulu")
                return@button
            }
            val now = System.currentTimeMillis()
            val demo = NotifEntry(
                key = "demo-$now",
                pkg = packageName,
                appLabel = "Sally",
                icon = null,
                title = "Tes popup",
                bigTitle = "",
                text = "Blur realtime di belakang popup ini",
                bigText = "Ini contoh isi notifikasi yang lebih panjang, untuk memastikan semua teks tampil.",
                subText = "Sub text",
                infoText = "Info",
                summaryText = "",
                lines = listOf("Baris pertama", "Baris kedua"),
                picture = null,
                actions = listOf(ActionItem("Balas", null), ActionItem("Arsipkan", null)),
                time = now,
                contentIntent = null
            )
            NotifStore.add(demo)
            Overlays.showPopup(demo)
        }

        return ScrollView(this).apply { addView(col) }
    }

    private fun button(col: LinearLayout, label: String, onClick: () -> Unit) {
        col.addView(
            Button(this).apply {
                text = label
                setOnClickListener { onClick() }
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = d(12) }
        )
    }

    private fun refreshStatus() {
        val listener = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        val overlay = Settings.canDrawOverlays(this)
        status.text = "Akses notifikasi: ${yn(listener)}\n" +
            "Tampil di atas aplikasi: ${yn(overlay)}\n" +
            "Blur realtime: ${yn(CaptureEngine.isRunning)}"
    }

    private fun yn(v: Boolean) = if (v) "aktif" else "belum"

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun d(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
