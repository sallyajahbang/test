package com.example.headsup

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Menerima semua notifikasi di HP ini (butuh izin "Akses notifikasi").
 * Notifikasi asli dibatalkan lalu diganti popup custom.
 */
class HeadsUpListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // Jangan memproses notifikasi dari aplikasi ini sendiri
        if (sbn.packageName == packageName) return

        // Notifikasi berkelanjutan (musik, layanan latar) dibiarkan tampil apa adanya
        if (sbn.isOngoing) return

        // Tanpa izin overlay, notifikasi asli tetap tampil agar tidak hilang
        if (!OverlayPopup.canShow(applicationContext)) return

        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && body.isBlank()) return

        val appName = try {
            val info = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            sbn.packageName
        }

        // Ganti notifikasi bawaan dengan popup custom
        cancelNotification(sbn.key)
        OverlayPopup.show(applicationContext, appName, title.ifBlank { appName }, body, sbn.packageName)
    }
}
