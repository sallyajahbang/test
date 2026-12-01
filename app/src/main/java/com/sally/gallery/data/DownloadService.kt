package com.sally.gallery.data

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service yang menjaga unduhan tetap jalan saat app di latar belakang.
 * - Satu notifikasi progres untuk unduhan yang sedang aktif.
 * - Notifikasi terpisah saat sebuah unduhan selesai atau gagal.
 * Service berhenti sendiri saat tidak ada unduhan yang aktif.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lastStatus = HashMap<Long, DownloadStatus>()
    private var seeded = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels()
        scope.launch {
            DownloadManager.items.collect { onItemsChanged(it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Harus dipanggil setiap kali service dimulai, dalam 5 detik, supaya tidak ditutup sistem.
        ServiceCompat.startForeground(
            this,
            PROGRESS_ID,
            buildProgress(DownloadManager.items.value.filter { it.isActive }),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun onItemsChanged(items: List<DownloadItem>) {
        items.forEach { item ->
            val previous = lastStatus.put(item.postId, item.status)
            // Riwayat yang sudah ada sebelum service dimulai tidak dikirimi notifikasi lagi.
            if (seeded && previous != item.status) {
                when (item.status) {
                    DownloadStatus.DONE -> postResult(item.postId, "Download complete", item.fileName)
                    DownloadStatus.FAILED -> postResult(item.postId, "Download failed", item.error ?: item.fileName)
                    else -> Unit
                }
            }
        }
        seeded = true

        val active = items.filter { it.isActive }
        if (active.isEmpty()) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            notify(PROGRESS_ID, buildProgress(active))
        }
    }

    private fun buildProgress(active: List<DownloadItem>): Notification {
        val known = active.filter { it.totalBytes > 0 }
        val total = known.sumOf { it.totalBytes }
        val done = known.sumOf { it.bytesDone }

        val title = if (active.size == 1) active[0].fileName else "${active.size} downloads"
        val text = when {
            active.all { it.status == DownloadStatus.QUEUED } -> "Queued"
            total > 0 -> "${done * 100 / total}%  •  ${formatBytes(done)} of ${formatBytes(total)}"
            else -> "Downloading..."
        }

        val builder = NotificationCompat.Builder(this, CH_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(launchIntent())
        if (total > 0) {
            builder.setProgress(100, (done * 100 / total).toInt(), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun postResult(postId: Long, title: String, text: String) {
        val notification = NotificationCompat.Builder(this, CH_RESULT)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(launchIntent())
            .build()
        notify(RESULT_BASE + (postId % 10_000).toInt(), notification)
    }

    @SuppressLint("MissingPermission")
    private fun notify(id: Int, notification: Notification) {
        val manager = NotificationManagerCompat.from(this)
        // Tanpa izin notifikasi, service tetap jalan; notifikasinya saja yang tidak tampil.
        if (!manager.areNotificationsEnabled()) return
        manager.notify(id, notification)
    }

    private fun launchIntent(): PendingIntent? {
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun createChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CH_PROGRESS, "Downloads in progress", NotificationManager.IMPORTANCE_LOW),
        )
        manager.createNotificationChannel(
            NotificationChannel(CH_RESULT, "Download results", NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    companion object {
        private const val CH_PROGRESS = "downloads_progress"
        private const val CH_RESULT = "downloads_result"
        private const val PROGRESS_ID = 1
        private const val RESULT_BASE = 1000

        /** Menjalankan service. Dipanggil saat ada unduhan baru atau yang dilanjutkan. */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        }
    }
}
