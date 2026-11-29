package com.sally.drive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Mengelola topic per jenis file.
 *
 * Peta jenis -> thread_id disimpan sebagai pesan index yang di-pin di General
 * grup. Karena itu, setelah aplikasi di-install ulang, peta dibaca kembali dari
 * grup dan topic yang sudah ada tidak dibuat ulang.
 */
class TopicManager(private val api: TelegramApi, private val chatId: String) {

    private val mutex = Mutex()
    private var loaded = false
    private var indexId = 0L
    private val topics = HashMap<String, Long>()

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    /** Membaca peta topic dari grup. Dipanggil saat hubungkan dan sebelum upload pertama. */
    suspend fun load() = mutex.withLock { ensureLoaded() }

    /** Mengembalikan thread_id untuk jenis file. Topic baru dibuat hanya jika belum ada. */
    suspend fun threadFor(type: FileType): Long = mutex.withLock {
        ensureLoaded()
        topics[type.name] ?: createTopic(type)
    }

    /** Dipakai jika topic ternyata sudah dihapus di Telegram. */
    suspend fun recreate(type: FileType): Long = mutex.withLock {
        ensureLoaded()
        topics.remove(type.name)
        createTopic(type)
    }

    private suspend fun ensureLoaded() {
        if (loaded) return
        val chat = io { api.call("getChat", mapOf("chat_id" to chatId)).getJSONObject("result") }
        if (!chat.optBoolean("is_forum")) {
            throw IllegalStateException("Grup ini belum mengaktifkan Topics")
        }
        val pinned = chat.optJSONObject("pinned_message")
        val parsed = pinned?.let { parseIndex(it.optString("text")) }
        if (pinned != null && parsed != null) {
            indexId = pinned.getLong("message_id")
            topics.putAll(parsed)
        } else {
            createIndex()
        }
        loaded = true
    }

    private suspend fun createTopic(type: FileType): Long {
        val id = io {
            api.call(
                "createForumTopic",
                mapOf("chat_id" to chatId, "name" to type.topicName),
            ).getJSONObject("result").getLong("message_thread_id")
        }
        topics[type.name] = id
        saveIndex()
        return id
    }

    private suspend fun createIndex() {
        val res = io { api.call("sendMessage", mapOf("chat_id" to chatId, "text" to indexText())) }
        indexId = res.getJSONObject("result").getLong("message_id")
        io {
            api.call(
                "pinChatMessage",
                mapOf("chat_id" to chatId, "message_id" to indexId.toString(), "disable_notification" to "true"),
            )
        }
    }

    private suspend fun saveIndex() {
        try {
            io {
                api.call(
                    "editMessageText",
                    mapOf("chat_id" to chatId, "message_id" to indexId.toString(), "text" to indexText()),
                )
            }
        } catch (e: TelegramException) {
            if (e.message.orEmpty().contains("not modified", ignoreCase = true)) return
            createIndex()
        }
    }

    private fun indexText(): String {
        val t = JSONObject()
        topics.forEach { (k, v) -> t.put(k, v) }
        val root = JSONObject().put("topics", t)
        return "SallyDrive · index topik (jangan dihapus)\n$root"
    }

    private fun parseIndex(text: String): Map<String, Long>? {
        val s = text.indexOf('{')
        val e = text.lastIndexOf('}')
        if (s < 0 || e <= s) return null
        return try {
            val o = JSONObject(text.substring(s, e + 1)).getJSONObject("topics")
            val out = HashMap<String, Long>()
            o.keys().forEach { k -> out[k] = o.getLong(k) }
            out
        } catch (e: Exception) {
            null
        }
    }
}
