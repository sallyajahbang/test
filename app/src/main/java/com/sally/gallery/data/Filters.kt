package com.sally.gallery.data

/**
 * Urutan yang dikirim ke server lewat meta-tag.
 * serverTag = null berarti diurutkan di sisi aplikasi (durasi, karena field durasi tidak ada di filter server).
 * Verifikasi meta-tag sort:* di cheatsheet API sebelum rilis.
 */
enum class SortMode(val label: String, val serverTag: String?) {
    NEWEST("Terbaru", "sort:id:desc"),
    OLDEST("Terlama", "sort:id:asc"),
    POPULAR("Popularitas tertinggi", "sort:score:desc"),
    LEAST_POPULAR("Popularitas terendah", "sort:score:asc"),
    LONGEST("Durasi terpanjang", null),
    SHORTEST("Durasi terpendek", null),
}

/** Filter waktu diterapkan di sisi aplikasi terhadap created_at. */
enum class TimeRange(val label: String, val seconds: Long?) {
    ANY("Kapan saja", null),
    HOUR("1 jam terakhir", 3_600L),
    DAY("24 jam terakhir", 86_400L),
    WEEK("7 hari terakhir", 7 * 86_400L),
    MONTH("30 hari terakhir", 30 * 86_400L),
    YEAR("1 tahun terakhir", 365 * 86_400L),
}

enum class MediaFilter(val label: String) {
    ALL("Semua"),
    VIDEO("Video"),
    IMAGE("Gambar"),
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
