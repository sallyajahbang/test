package com.sally.notif

import android.app.Notification
import android.content.ComponentName
import android.graphics.Bitmap
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Menerima semua notifikasi dan mengambil seluruh isinya. */
class NotifListener : NotificationListenerService() {

    override fun onListenerConnected() {
        Overlays.init(this)
        Overlays.showTrigger()
        KeepAliveService.start(this)
    }

    override fun onListenerDisconnected() {
        requestRebind(ComponentName(this, NotifListener::class.java))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val entry = extract(sbn) ?: return
        NotifStore.add(entry)
        // Notifikasi yang sedang berjalan (musik, navigasi) masuk daftar, tapi tidak memunculkan popup.
        if (!sbn.isOngoing) Overlays.showPopup(entry)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        NotifStore.remove(sbn.key)
    }

    private fun extract(sbn: StatusBarNotification): NotifEntry? {
        val n = sbn.notification
        val x = n.extras

        fun str(key: String): String = x.getCharSequence(key)?.toString()?.trim().orEmpty()

        val lines = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.map { it.toString().trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

        val picture = x.get(Notification.EXTRA_PICTURE) as? Bitmap

        val actions = n.actions
            ?.map { ActionItem(it.title?.toString()?.trim().orEmpty(), it.actionIntent) }
            ?.filter { it.label.isNotEmpty() }
            .orEmpty()

        val entry = NotifEntry(
            key = sbn.key,
            pkg = sbn.packageName,
            appLabel = labelOf(sbn.packageName),
            icon = iconOf(sbn.packageName),
            title = str(Notification.EXTRA_TITLE),
            bigTitle = str(Notification.EXTRA_TITLE_BIG),
            text = str(Notification.EXTRA_TEXT),
            bigText = str(Notification.EXTRA_BIG_TEXT),
            subText = str(Notification.EXTRA_SUB_TEXT),
            infoText = str(Notification.EXTRA_INFO_TEXT),
            summaryText = str(Notification.EXTRA_SUMMARY_TEXT),
            lines = lines,
            picture = picture,
            actions = actions,
            time = sbn.postTime,
            contentIntent = n.contentIntent
        )

        val hasContent = listOf(
            entry.title, entry.bigTitle, entry.text, entry.bigText,
            entry.subText, entry.infoText, entry.summaryText
        ).any { it.isNotEmpty() } || lines.isNotEmpty() || picture != null || actions.isNotEmpty()

        return if (hasContent) entry else null
    }

    private fun labelOf(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    private fun iconOf(pkg: String) = try {
        packageManager.getApplicationIcon(pkg)
    } catch (e: Exception) {
        null
    }
}
