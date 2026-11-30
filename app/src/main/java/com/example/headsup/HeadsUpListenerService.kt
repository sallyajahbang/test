package com.example.headsup

import android.app.Notification
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Menerima semua notifikasi di HP ini (butuh izin "Akses notifikasi").
 * Notifikasi asli dibatalkan lalu diganti popup custom yang berisi
 * ikon, teks, gambar, progress, dan semua tombol aksi (termasuk balas).
 */
class HeadsUpListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // Jangan memproses notifikasi dari aplikasi ini sendiri
        if (sbn.packageName == packageName) return

        // Notifikasi berkelanjutan (musik, layanan latar) dibiarkan tampil apa adanya
        if (sbn.isOngoing) return

        // Tanpa izin overlay, notifikasi asli tetap tampil agar tidak hilang
        if (!OverlayPopup.canShow(applicationContext)) return

        val n = sbn.notification
        val extras = n.extras

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val infoText = extras.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString()
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.map { it.toString() }
            .orEmpty()
        val messages = parseMessages(extras)

        if (title.isBlank() && body.isBlank() && bigText.isNullOrBlank() && lines.isEmpty() && messages.isEmpty()) {
            return
        }

        val appLabel = try {
            val info = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            sbn.packageName
        }

        val appIcon = try {
            packageManager.getApplicationIcon(sbn.packageName)
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }

        val largeIcon = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            n.getLargeIcon()?.loadDrawable(applicationContext)
        } else {
            null
        }

        @Suppress("DEPRECATION")
        val picture = extras.getParcelable<Bitmap>(Notification.EXTRA_PICTURE)

        val progress = if (extras.containsKey(Notification.EXTRA_PROGRESS)) {
            extras.getInt(Notification.EXTRA_PROGRESS)
        } else {
            null
        }
        val progressMax = if (extras.containsKey(Notification.EXTRA_PROGRESS_MAX)) {
            extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        } else {
            null
        }

        val actions = n.actions?.mapNotNull { a ->
            a.actionIntent?.let { ActionItem(a.title ?: "", it, a.remoteInputs) }
        } ?: emptyList()

        val data = PopupData(
            packageName = sbn.packageName,
            appName = appLabel,
            appIcon = appIcon,
            channelId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) n.channelId else null,
            postTime = sbn.postTime,
            title = title.ifBlank { appLabel },
            body = body,
            bigText = bigText?.takeIf { it.isNotBlank() && it != body },
            subText = subText,
            infoText = infoText,
            messages = messages + lines,
            largeIcon = largeIcon,
            picture = picture,
            progress = progress,
            progressMax = progressMax,
            contentIntent = n.contentIntent,
            actions = actions
        )

        // Ganti notifikasi bawaan dengan popup custom
        cancelNotification(sbn.key)
        OverlayPopup.show(applicationContext, data)
    }

    /** Mengambil isi percakapan (MessagingStyle) dari extras notifikasi. */
    @Suppress("DEPRECATION")
    private fun parseMessages(extras: Bundle): List<String> {
        val arr = extras.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return emptyList()
        return arr.mapNotNull { p ->
            val b = p as? Bundle ?: return@mapNotNull null
            val text = b.getCharSequence("text") ?: return@mapNotNull null
            val sender = b.getCharSequence("sender")
            if (sender != null) "$sender: $text" else text.toString()
        }.takeLast(5)
    }
}
