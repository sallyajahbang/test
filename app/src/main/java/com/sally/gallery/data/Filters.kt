package com.sally.gallery.data

/**
 * Urutan yang dikirim ke server lewat meta-tag.
 * serverTag = null berarti diurutkan di sisi aplikasi (durasi, karena field durasi tidak ada di filter server).
 * Verifikasi meta-tag sort:* di cheatsheet API sebelum rilis.
 */
enum class SortMode(val label: String, val serverTag: String?) {
    NEWEST("Newest", "sort:id:desc"),
    OLDEST("Oldest", "sort:id:asc"),
    POPULAR("Most popular", "sort:score:desc"),
    LEAST_POPULAR("Least popular", "sort:score:asc"),
    LONGEST("Longest duration", null),
    SHORTEST("Shortest duration", null),
}

/** Filter waktu diterapkan di sisi aplikasi terhadap created_at. */
enum class TimeRange(val label: String, val seconds: Long?) {
    ANY("Any time", null),
    HOUR("Last hour", 3_600L),
    DAY("Last 24 hours", 86_400L),
    WEEK("Last 7 days", 7 * 86_400L),
    MONTH("Last 30 days", 30 * 86_400L),
    YEAR("Last year", 365 * 86_400L),
}

enum class MediaFilter(val label: String) {
    ALL("All"),
    VIDEO("Videos"),
    IMAGE("Images"),
}

/** Filter lokal: waktu, jenis media, dan urutan durasi. */
fun List<Post>.applyLocal(
    sort: SortMode,
    time: TimeRange,
    media: MediaFilter,
    nowSec: Long = System.currentTimeMillis() / 1000,
): List<Post> {
    val window = time.seconds
    var out: List<Post> = this

    if (window != null) {
        out = out.filter { post -> post.createdAt?.let { nowSec - it <= window } ?: false }
    }

    out = when (media) {
        MediaFilter.ALL -> out
        MediaFilter.VIDEO -> out.filter { it.type == MediaType.VIDEO }
        MediaFilter.IMAGE -> out.filter { it.type == MediaType.IMAGE }
    }

    return when (sort) {
        SortMode.LONGEST -> out.sortedByDescending { it.durationSec ?: -1.0 }
        SortMode.SHORTEST -> out.sortedBy { it.durationSec ?: Double.MAX_VALUE }
        else -> out
    }
}
