package com.sally.drive

import org.json.JSONArray
import org.json.JSONObject

/** Jenis file. Setiap jenis punya satu topic di grup. */
enum class FileType(val label: String, val topicName: String, val emoji: String) {
    IMAGE("Foto", "Foto", "🖼"),
    VIDEO("Video", "Video", "🎬"),
    AUDIO("Audio", "Audio", "🎵"),
    DOCUMENT("Dokumen", "Dokumen", "📄"),
    ARCHIVE("Arsip", "Arsip", "📦"),
    OTHER("Lainnya", "Lainnya", "🗂");

    companion object {
        private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp")
        private val videoExt = setOf("mp4", "mkv", "mov", "webm", "avi", "3gp", "m4v")
        private val audioExt = setOf("mp3", "m4a", "wav", "flac", "ogg", "aac", "opus")
        private val docExt = setOf(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "rtf", "odt", "epub"
        )
        private val archiveExt = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")

        fun of(name: String, mime: String): FileType {
            val ext = name.substringAfterLast('.', "").lowercase()
            return when {
                ext in archiveExt || mime.contains("zip") || mime.contains("compressed") -> ARCHIVE
                ext in imageExt || mime.startsWith("image/") -> IMAGE
                ext in videoExt || mime.startsWith("video/") -> VIDEO
                ext in audioExt || mime.startsWith("audio/") -> AUDIO
                ext in docExt || mime.startsWith("text/") || mime.contains("pdf") ||
                    mime.contains("officedocument") || mime.contains("msword") ||
                    mime.contains("ms-excel") || mime.contains("ms-powerpoint") -> DOCUMENT
                else -> OTHER
            }
        }
    }
}

/** Satu bagian berkas. Telegram membatasi unduhan ke 20 MB, jadi berkas besar dipecah. */
data class Part(val messageId: Long, val fileId: String, val size: Long) {
    fun toJson(): JSONObject = JSONObject()
        .put("m", messageId)
        .put("f", fileId)
        .put("s", size)

    companion object {
        fun fromJson(o: JSONObject) = Part(o.getLong("m"), o.getString("f"), o.getLong("s"))
    }
}

data class Entry(
    val id: String,
    val name: String,
    val mime: String,
    val size: Long,
    val type: FileType,
    val parts: List<Part>,
    val createdAt: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("mime", mime)
        .put("size", size)
        .put("type", type.name)
        .put("created", createdAt)
        .put("parts", JSONArray().apply { parts.forEach { put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): Entry {
            val arr = o.getJSONArray("parts")
            val parts = (0 until arr.length()).map { Part.fromJson(arr.getJSONObject(it)) }
            return Entry(
                id = o.getString("id"),
                name = o.getString("name"),
                mime = o.getString("mime"),
                size = o.getLong("size"),
                type = FileType.valueOf(o.getString("type")),
                parts = parts,
                createdAt = o.getLong("created"),
            )
        }
    }
}
