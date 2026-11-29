package com.sally.drive

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.math.min

data class Progress(val label: String, val fraction: Float)

/**
 * Operasi penyimpanan: unggah (dipecah jika besar), unduh, dan hapus.
 * Berjalan di scope aplikasi agar tidak berhenti saat layar berganti.
 */
object Cloud {
    /** Ukuran tiap bagian. Di bawah 20 MB agar bisa diunduh lewat Bot API. */
    const val CHUNK = 19L * 1024 * 1024

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val progress = MutableStateFlow<Progress?>(null)
    val revision = MutableStateFlow(0)
    val events = MutableSharedFlow<String>(extraBufferCapacity = 16)

    private var api: TelegramApi? = null
    private var chatId = ""
    private var topics: TopicManager? = null

    val isConfigured: Boolean get() = api != null

    fun restore(ctx: Context) {
        Catalog.init(ctx)
        if (api != null) return
        val token = Prefs.token(ctx) ?: return
        val chat = Prefs.chatId(ctx) ?: return
        val a = TelegramApi(token)
        api = a
        chatId = chat
        topics = TopicManager(a, chat)
    }

    /** Memeriksa token dan grup, lalu menyimpannya. Melempar exception bila gagal. */
    suspend fun connect(ctx: Context, token: String, chat: String) {
        Catalog.init(ctx)
        val a = TelegramApi(token)
        val tm = TopicManager(a, chat)
        withContext(Dispatchers.IO) { a.call("getMe") }
        tm.load()
        Prefs.save(ctx, token, chat)
        api = a
        chatId = chat
        topics = tm
    }

    fun disconnect(ctx: Context) {
        Prefs.clear(ctx)
        api = null
        topics = null
        chatId = ""
    }

    fun upload(ctx: Context, uris: List<Uri>) {
        scope.launch {
            val a = api
            val tm = topics
            if (a == null || tm == null) {
                events.emit("Belum terhubung ke grup")
                return@launch
            }
            uris.forEachIndexed { i, uri ->
                val (name, size, mime) = queryMeta(ctx, uri)
                try {
                    uploadOne(ctx, a, tm, uri, name, mime, size) { f ->
                        progress.value = Progress("Mengunggah $name (${i + 1}/${uris.size})", f)
                    }
                    revision.value++
                } catch (e: Exception) {
                    events.emit("Gagal unggah $name: ${e.message}")
                }
            }
            progress.value = null
        }
    }

    private suspend fun uploadOne(
        ctx: Context,
        a: TelegramApi,
        tm: TopicManager,
        uri: Uri,
        name: String,
        mime: String,
        sizeHint: Long,
        onProgress: (Float) -> Unit,
    ) {
        val type = FileType.of(name, mime)
        val multi = sizeHint < 0 || sizeHint > CHUNK
        val total = if (sizeHint > 0) sizeHint else 0L
        val parts = mutableListOf<Part>()
        var doneBytes = 0L
        val chunk = File(ctx.cacheDir, "upload_chunk.bin")

        try {
            val input = ctx.contentResolver.openInputStream(uri) ?: error("berkas tidak bisa dibuka")
            input.use { src ->
                while (true) {
                    val written = withContext(Dispatchers.IO) {
                        chunk.outputStream().use { copyLimited(src, it, CHUNK) }
                    }
                    if (written == 0L) break
                    val partName = if (multi) "$name.part%03d".format(parts.size + 1) else name
                    val base = doneBytes
                    val part = sendPart(a, tm, type, chunk, partName, mime, name) { sent ->
                        if (total > 0) onProgress(min(1f, (base + sent).toFloat() / total))
                    }
                    parts += part
                    doneBytes += written
                }
            }
        } finally {
            chunk.delete()
        }

        if (parts.isEmpty()) error("berkas kosong")
        Catalog.add(
            Entry(
                id = UUID.randomUUID().toString(),
                name = name,
                mime = mime,
                size = doneBytes,
                type = type,
                parts = parts,
                createdAt = System.currentTimeMillis(),
            )
        )
    }

    private suspend fun sendPart(
        a: TelegramApi,
        tm: TopicManager,
        type: FileType,
        file: File,
        partName: String,
        mime: String,
        caption: String,
        onSent: (Long) -> Unit,
    ): Part {
        var thread = tm.threadFor(type)
        var retried = false
        while (true) {
            try {
                val res = withContext(Dispatchers.IO) {
                    a.sendDocument(chatId, thread, file, partName, mime, caption) { sent, _ -> onSent(sent) }
                }
                val msg = res.getJSONObject("result")
                val doc = msg.getJSONObject("document")
                return Part(
                    msg.getLong("message_id"),
                    doc.getString("file_id"),
                    doc.optLong("file_size", file.length()),
                )
            } catch (e: TelegramException) {
                val topicGone = e.message.orEmpty().contains("thread", ignoreCase = true)
                if (topicGone && !retried) {
                    retried = true
                    thread = tm.recreate(type)
                    continue
                }
                throw e
            }
        }
    }

    fun download(ctx: Context, entry: Entry) {
        scope.launch {
            val a = api ?: return@launch
            progress.value = Progress("Mengunduh ${entry.name}", 0f)
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, entry.name)
                    put(MediaStore.Downloads.MIME_TYPE, entry.mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, "Download/SallyDrive")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("gagal membuat berkas")
                val out = ctx.contentResolver.openOutputStream(uri) ?: error("berkas tidak bisa ditulis")
                out.use { o ->
                    entry.parts.forEachIndexed { i, part ->
                        val path = withContext(Dispatchers.IO) { a.getFilePath(part.fileId) }
                        withContext(Dispatchers.IO) { a.download(path, o) }
                        progress.value = Progress("Mengunduh ${entry.name}", (i + 1f) / entry.parts.size)
                    }
                }
                ctx.contentResolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                    null, null,
                )
                events.emit("Tersimpan di Download/SallyDrive: ${entry.name}")
            } catch (e: Exception) {
                events.emit("Gagal unduh: ${e.message}")
            } finally {
                progress.value = null
            }
        }
    }

    fun delete(entry: Entry) {
        scope.launch {
            val a = api ?: return@launch
            entry.parts.forEach { p ->
                try {
                    withContext(Dispatchers.IO) {
                        a.call("deleteMessage", mapOf("chat_id" to chatId, "message_id" to p.messageId.toString()))
                    }
                } catch (e: TelegramException) {
                    // Pesan sudah tidak ada, lanjutkan
                }
            }
            Catalog.remove(entry.id)
            revision.value++
            events.emit("Dihapus: ${entry.name}")
        }
    }

    private fun queryMeta(ctx: Context, uri: Uri): Triple<String, Long, String> {
        var name = "berkas_${System.currentTimeMillis()}"
        var size = -1L
        ctx.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null, null, null,
        )?.use { c ->
            if (c.moveToFirst()) {
                name = c.getString(0) ?: name
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
        val mime = ctx.contentResolver.getType(uri) ?: "application/octet-stream"
        return Triple(name, size, mime)
    }

    private fun copyLimited(input: InputStream, out: OutputStream, limit: Long): Long {
        val buf = ByteArray(128 * 1024)
        var total = 0L
        while (total < limit) {
            val want = min(buf.size.toLong(), limit - total).toInt()
            val n = input.read(buf, 0, want)
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
        }
        return total
    }
}
