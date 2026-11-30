package com.sally.gallery.data

import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Bentuk mentah satu post dari API (dapi, json=1).
 * Nama field mengikuti response API. Field yang belum pasti (duration, source)
 * dibuat nullable supaya parsing tidak gagal.
 */
@Serializable
data class RawPost(
    val id: Long,
    val file_url: String? = null,
    val sample_url: String? = null,
    val preview_url: String? = null,
    val tags: String = "",
    val score: Int = 0,
    val created_at: String? = null,
    val duration: Double? = null,
    val source: String? = null,
)

@Serializable
data class ApiError(
    val success: Boolean? = null,
    val message: String? = null,
)

enum class MediaType { IMAGE, VIDEO, UNKNOWN }

/** Model yang dipakai UI. */
data class Post(
    val id: Long,
    val mediaUrl: String,
    val thumbUrl: String?,
    val type: MediaType,
    val tags: List<String>,
    val score: Int,
    val createdAt: Long?,
    val durationSec: Double?,
    val source: String?,
)

private val VIDEO_EXTENSIONS = setOf("mp4", "webm", "mkv", "mov", "m4v")
private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

fun mediaTypeOf(url: String): MediaType {
    val ext = url.substringBefore('?').substringAfterLast('.', "").lowercase()
    return when (ext) {
        in VIDEO_EXTENSIONS -> MediaType.VIDEO
        in IMAGE_EXTENSIONS -> MediaType.IMAGE
        else -> MediaType.UNKNOWN
    }
}

fun RawPost.toPost(): Post? {
    val media = file_url?.takeIf { it.isNotBlank() } ?: return null
    val type = mediaTypeOf(media)
    return Post(
        id = id,
        mediaUrl = media,
        thumbUrl = preview_url ?: sample_url ?: media.takeIf { type == MediaType.IMAGE },
        type = type,
        tags = tags.split(' ').filter { it.isNotBlank() },
        score = score,
        createdAt = parseCreatedAt(created_at),
        durationSec = duration,
        source = source,
    )
}

/** Format Gelbooru-style: "Mon Nov 30 12:00:00 +0000 2026", atau epoch detik. */
private fun parseCreatedAt(raw: String?): Long? {
    if (raw.isNullOrBlank()) return null
    raw.toLongOrNull()?.let { return it }
    return runCatching {
        SimpleDateFormat("EEE MMM dd HH:mm:ss Z yyyy", Locale.US).parse(raw)?.let { it.time / 1000 }
    }.getOrNull()
}
