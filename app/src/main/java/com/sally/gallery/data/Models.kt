package com.sally.gallery.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import java.text.SimpleDateFormat
import java.util.Locale

/** Bentuk mentah satu post dari API. Field yang tidak dikenal diabaikan oleh parser. */
@Serializable
data class RawPost(
    val id: Long,
    val file_url: String? = null,
    val sample_url: String? = null,
    val preview_url: String? = null,
    val tags: String = "",
    val score: Int = 0,
    val created_at: JsonPrimitive? = null,
    val duration: Double? = null,
    val width: Int? = null,
    val height: Int? = null,
    val source: String? = null,
)

@Serializable
data class ApiError(
    val success: Boolean = true,
    val message: String? = null,
)

enum class MediaType { IMAGE, VIDEO, UNKNOWN }

/** Post yang sudah dibersihkan untuk dipakai UI. */
data class Post(
    val id: Long,
    val mediaUrl: String,
    val thumbUrl: String?,
    val type: MediaType,
    val tags: List<String>,
    val score: Int,
    val createdAt: Long?,
    val durationSec: Double?,
    val width: Int?,
    val height: Int?,
    val source: String?,
) {
    /** Lebar dibagi tinggi, null kalau API tidak memberi ukuran. */
    val aspectRatio: Float?
        get() {
            val w = width ?: return null
            val h = height ?: return null
            return if (w > 0 && h > 0) w.toFloat() / h.toFloat() else null
        }
}

private val videoExt = setOf("mp4", "webm", "mkv", "mov", "m4v")
private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

fun mediaTypeOf(url: String): MediaType {
    val path = url.substringBefore('?').lowercase(Locale.ROOT)
    val ext = path.substringAfterLast('.', "")
    return when (ext) {
        in videoExt -> MediaType.VIDEO
        in imageExt -> MediaType.IMAGE
        else -> MediaType.UNKNOWN
    }
}

fun RawPost.toPost(): Post? {
    val media = file_url ?: return null
    val type = mediaTypeOf(media)
    val thumb = preview_url ?: sample_url ?: if (type == MediaType.IMAGE) media else null
    return Post(
        id = id,
        mediaUrl = media,
        thumbUrl = thumb,
        type = type,
        tags = tags.split(' ').filter { it.isNotBlank() },
        score = score,
        createdAt = parseCreatedAt(created_at),
        durationSec = duration,
        width = width,
        height = height,
        source = source,
    )
}

/** Mendukung created_at berupa epoch (detik) atau format "EEE MMM dd HH:mm:ss Z yyyy". Hasil dalam detik. */
fun parseCreatedAt(value: JsonPrimitive?): Long? {
    if (value == null) return null
    val text = value.content
    text.toLongOrNull()?.let { return it }
    return try {
        SimpleDateFormat("EEE MMM dd HH:mm:ss Z yyyy", Locale.US)
            .parse(text)?.time?.div(1000)
    } catch (e: Exception) {
        null
    }
}
