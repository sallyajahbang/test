package com.sally.gallery.data

import android.content.Context
import android.webkit.MimeTypeMap
import com.sally.gallery.net.Network
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

enum class DownloadStatus { QUEUED, RUNNING, PAUSED, DONE, FAILED, CANCELLED }

data class DownloadItem(
    val postId: Long,
    val fileName: String,
    val mediaUrl: String,
    val mime: String,
    val isVideo: Boolean,
    val status: DownloadStatus,
    val bytesDone: Long = 0L,
    val totalBytes: Long = -1L,
    val location: String? = null,
    val error: String? = null,
) {
    val isActive: Boolean
        get() = status == DownloadStatus.QUEUED || status == DownloadStatus.RUNNING

    val isFinished: Boolean
        get() = status == DownloadStatus.DONE || status == DownloadStatus.CANCELLED

    /** Progres 0..1, null kalau ukuran file tidak diketahui. */
    val fraction: Float?
        get() = if (totalBytes > 0) (bytesDone.toFloat() / totalBytes).coerceIn(0f, 1f) else null
}

/**
 * Pengelola unduhan. Daftar ini dibaca UI lewat [items].
 * - Maksimal [CONCURRENCY] unduhan berjalan bersamaan, sisanya antre.
 * - Pause menyimpan file sementara dan melanjutkan lewat HTTP Range.
 * - Unduhan dijalankan di DownloadService (foreground) supaya tetap hidup di latar belakang.
 */
object DownloadManager {
    private const val CONCURRENCY = 2
    private const val USER_AGENT = "SallyGallery/0.1"

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(CONCURRENCY)
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val calls = ConcurrentHashMap<Long, Call>()

    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    /** Dipanggil sekali dari Application.onCreate. */
    fun init(context: Context) {
        if (!::appContext.isInitialized) appContext = context.applicationContext
    }

    fun find(postId: Long): DownloadItem? = _items.value.firstOrNull { it.postId == postId }

    /** Memulai unduhan. Kalau post ini sedang aktif, tidak dimulai ulang. */
    fun enqueue(post: Post) {
        if (find(post.id)?.isActive == true) return

        val ext = post.mediaUrl.substringBefore('?').substringAfterLast('.', "")
            .lowercase()
            .ifEmpty { if (post.type == MediaType.VIDEO) "mp4" else "jpg" }
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if (post.type == MediaType.VIDEO) "video/mp4" else "image/jpeg"

        val item = DownloadItem(
            postId = post.id,
            fileName = "sally_${post.id}.$ext",
            mediaUrl = post.mediaUrl,
            mime = mime,
            isVideo = post.type == MediaType.VIDEO,
            status = DownloadStatus.QUEUED,
        )
        _items.update { list -> list.filterNot { it.postId == post.id } + item }
        DownloadService.start(appContext)
        launch(post.id)
    }

    fun pause(postId: Long) {
        val item = find(postId) ?: return
        if (!item.isActive) return
        update(postId) { it.copy(status = DownloadStatus.PAUSED) }
        calls.remove(postId)?.cancel()
        jobs.remove(postId)?.cancel()
    }

    fun resume(postId: Long) {
        val item = find(postId) ?: return
        if (item.status != DownloadStatus.PAUSED && item.status != DownloadStatus.FAILED) return
        update(postId) { it.copy(status = DownloadStatus.QUEUED, error = null) }
        DownloadService.start(appContext)
        launch(postId)
    }

    /** Membatalkan unduhan dan menghapus file sementaranya. */
    fun cancel(postId: Long) {
        val item = find(postId) ?: return
        if (item.status == DownloadStatus.DONE) return
        update(postId) { it.copy(status = DownloadStatus.CANCELLED, error = null) }
        calls.remove(postId)?.cancel()
        jobs.remove(postId)?.cancel()
        partialFile(postId).delete()
    }

    /** Menghapus item yang sudah selesai dari daftar. File hasil tidak ikut dihapus. */
    fun remove(postId: Long) {
        if (find(postId)?.isActive == true) return
        _items.update { list -> list.filterNot { it.postId == postId } }
    }

    fun clearFinished() {
        _items.update { list -> list.filterNot { it.isFinished } }
    }

    private fun launch(postId: Long) {
        jobs[postId] = scope.launch {
            gate.withPermit { runDownload(postId) }
        }
    }

    private suspend fun runDownload(postId: Long) {
        try {
            update(postId) { it.copy(status = DownloadStatus.RUNNING, error = null) }
            fetch(postId)

            val item = find(postId) ?: return
            val partial = partialFile(postId)
            if (item.totalBytes > 0 && partial.length() < item.totalBytes) {
                throw ApiException("Connection lost. Tap resume to continue.")
            }
            val location = Downloader.publish(appContext, item.fileName, item.mime, partial)
            partial.delete()
            update(postId) {
                it.copy(
                    status = DownloadStatus.DONE,
                    location = location,
                    bytesDone = maxOf(it.bytesDone, it.totalBytes),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Pause dan cancel memutus koneksi dengan sengaja, jadi statusnya tidak ditimpa.
            val status = find(postId)?.status
            if (status == DownloadStatus.PAUSED || status == DownloadStatus.CANCELLED) return
            update(postId) { it.copy(status = DownloadStatus.FAILED, error = e.message ?: "Download failed") }
        } finally {
            calls.remove(postId)
            jobs.remove(postId)
        }
    }

    /** Mengunduh ke file sementara. Kalau file sudah ada, lanjut dari byte terakhir. */
    private suspend fun fetch(postId: Long, allowRestart: Boolean = true) {
        val item = find(postId) ?: return
        val partial = partialFile(postId)
        val offset = if (partial.exists()) partial.length() else 0L

        val request = Request.Builder()
            .url(item.mediaUrl)
            .header("User-Agent", USER_AGENT)
            .apply { if (offset > 0) header("Range", "bytes=$offset-") }
            .build()
        val call = Network.client.newCall(request)
        calls[postId] = call

        val restart = call.execute().use { resp ->
            // Range di luar ukuran file: file sementara tidak cocok dengan server, mulai dari awal.
            if (resp.code == 416 && offset > 0 && allowRestart) return@use true
            if (!resp.isSuccessful) throw ApiException("Download failed: HTTP ${resp.code}")
            val body = resp.body ?: throw ApiException("Download failed: empty response")

            // 206 berarti server menerima Range, jadi file dilanjutkan. Selain itu ditulis ulang.
            val append = resp.code == 206 && offset > 0
            val base = if (append) offset else 0L
            val remaining = body.contentLength()
            val total = if (remaining >= 0) base + remaining else -1L
            update(postId) { it.copy(bytesDone = base, totalBytes = total) }

            body.byteStream().use { input ->
                FileOutputStream(partial, append).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var done = base
                    var lastUpdate = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        done += read
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate >= 250) {
                            lastUpdate = now
                            update(postId) { it.copy(bytesDone = done) }
                        }
                    }
                    update(postId) { it.copy(bytesDone = done) }
                }
            }
            false
        }

        if (restart) {
            partial.delete()
            fetch(postId, allowRestart = false)
        }
    }

    private fun partialFile(postId: Long): File {
        val dir = File(appContext.filesDir, "downloads").apply { mkdirs() }
        return File(dir, "$postId.part")
    }

    private fun update(postId: Long, transform: (DownloadItem) -> DownloadItem) {
        _items.update { list -> list.map { if (it.postId == postId) transform(it) else it } }
    }
}

/** Ukuran file dalam format yang mudah dibaca. Nilai negatif berarti tidak diketahui. */
fun formatBytes(bytes: Long): String = when {
    bytes < 0 -> "?"
    bytes < 1024 -> "$bytes B"
    bytes < 1024L * 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.1f MB".format(bytes / 1048576.0)
}
