package com.sally.drive

import okhttp3.FormBody
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.max

class TelegramException(val code: Int, message: String) : Exception(message)

/** Pembungkus Telegram Bot API. Memakai HTTP langsung, tanpa SDK pihak ketiga. */
class TelegramApi(private val token: String) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.MINUTES)
        .readTimeout(15, TimeUnit.MINUTES)
        .build()

    private val apiBase = "https://api.telegram.org/bot$token/"

    fun call(method: String, params: Map<String, String> = emptyMap()): JSONObject {
        val form = FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.build()
        return execute(Request.Builder().url(apiBase + method).post(form).build())
    }

    fun sendDocument(
        chatId: String,
        threadId: Long,
        file: File,
        fileName: String,
        mime: String,
        caption: String,
        onProgress: (Long, Long) -> Unit,
    ): JSONObject {
        val type = mime.toMediaTypeOrNull() ?: "application/octet-stream".toMediaType()
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", chatId)
            .addFormDataPart("message_thread_id", threadId.toString())
            .addFormDataPart("caption", caption.take(1000))
            .addFormDataPart("disable_content_type_detection", "true")
            .addFormDataPart("document", fileName, ProgressBody(file, type, onProgress))
            .build()
        return execute(Request.Builder().url(apiBase + "sendDocument").post(body).build())
    }

    fun getFilePath(fileId: String): String =
        call("getFile", mapOf("file_id" to fileId)).getJSONObject("result").getString("file_path")

    fun download(filePath: String, out: OutputStream) {
        val req = Request.Builder().url("https://api.telegram.org/file/bot$token/$filePath").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw TelegramException(resp.code, "unduh gagal (${resp.code})")
            resp.body?.byteStream()?.use { it.copyTo(out) }
        }
    }

    private fun execute(req: Request): JSONObject {
        for (attempt in 1..4) {
            val wait = http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = try {
                    JSONObject(raw)
                } catch (e: Exception) {
                    throw TelegramException(resp.code, "HTTP ${resp.code}")
                }
                if (json.optBoolean("ok")) return json
                val code = json.optInt("error_code")
                val retry = json.optJSONObject("parameters")?.optInt("retry_after", 0) ?: 0
                if (code == 429 && attempt < 4) return@use max(retry, 1)
                throw TelegramException(code, json.optString("description", "error"))
            }
            Thread.sleep(wait * 1000L)
        }
        throw TelegramException(0, "gagal setelah beberapa percobaan")
    }

    private class ProgressBody(
        private val file: File,
        private val type: MediaType,
        private val onProgress: (Long, Long) -> Unit,
    ) : RequestBody() {
        override fun contentType() = type
        override fun contentLength() = file.length()
        override fun writeTo(sink: BufferedSink) {
            val total = file.length()
            var sent = 0L
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    sink.write(buf, 0, n)
                    sent += n
                    onProgress(sent, total)
                }
            }
        }
    }
}
