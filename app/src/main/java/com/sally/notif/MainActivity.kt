package com.sally.notif

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import com.google.android.material.button.MaterialButton

/** Setup Sally dengan gaya Material 3. */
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
    }

    private fun buildUi(): ScrollView {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(48), dp(16), dp(24))
        }

        col.addView(TextView(this).apply {
            text = "Sally"
            md3(MdType.HEADLINE_SMALL, Md3.ON_SURFACE)
        })

        status = TextView(this).apply {
            md3(MdType.BODY_MEDIUM, Md3.ON_SURFACE_VARIANT, maxLines = 4)
            setPadding(0, dp(8), 0, dp(8))
        }
        col.addView(status)

        section(col, "Pengaturan")
        button(col, "Akses notifikasi", tonal = true) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        button(col, "Tampil di atas aplikasi", tonal = true) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        button(col, "Izin notifikasi", tonal = true) {
            if (Build.VERSION.SDK_INT >= 33) askNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        button(col, "Matikan optimasi baterai", tonal = true) {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }

        section(col, "Blur realtime")
        button(col, "Aktifkan blur (izinkan rekam layar)") {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            captureConsent.launch(mpm.createScreenCaptureIntent())
        }
        button(col, "Mulai layanan", tonal = true) {
            KeepAliveService.start(this)
        }

        section(col, "Coba")
        button(col, "Tampilkan popup contoh", tonal = true) {
            if (!Overlays.canDraw()) {
                toast("Izinkan tampil di atas aplikasi dulu")
                return@button
            }
            Overlays.showPopup(demoEntry())
        }

        return ScrollView(this).apply {
            setBackgroundColor(Md3.BACKGROUND)
            addView(col)
        }
    }

    private fun section(col: LinearLayout, label: String) {
        col.addView(
            TextView(this).apply {
                text = label
                md3(MdType.LABEL_LARGE, Md3.PRIMARY)
                setPadding(0, dp(24), 0, 0)
            }
        )
    }

    private fun button(col: LinearLayout, label: String, tonal: Boolean = false, onClick: () -> Unit) {
        val btn = if (tonal) {
            MaterialButton(this, null, com.google.android.material.R.attr.materialButtonTonalStyle)
        } else {
            MaterialButton(this)
        }
        btn.text = label
        btn.setOnClickListener { onClick() }
        col.addView(btn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
    }

    private fun demoEntry(): NotifEntry {
        val now = System.currentTimeMillis()
        return NotifEntry(
            key = "demo-$now",
            pkg = packageName,
            appLabel = "Sally",
            icon = packageManager.getApplicationIcon(packageName),
            title = "Contoh notifikasi",
            bigTitle = "",
            text = "Blur realtime di belakang popup ini",
            bigText = "Ini contoh isi notifikasi yang lebih panjang, untuk memastikan semua teks tampil dengan rapi.",
            subText = "Sub text",
            infoText = "Info",
            summaryText = "",
            lines = listOf("Baris pertama", "Baris kedua"),
            picture = null,
            actions = listOf(ActionItem("Balas", null), ActionItem("Arsipkan", null)),
            time = now,
            contentIntent = null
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
}
