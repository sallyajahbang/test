package com.sally.editor

enum class AspectRatio(val label: String, val w: Int, val h: Int) {
    LANDSCAPE_16_9("16:9", 16, 9),
    PORTRAIT_9_16("9:16", 9, 16),
    SQUARE_1_1("1:1", 1, 1),
    PORTRAIT_4_5("4:5", 4, 5),
    CINEMA_21_9("21:9", 21, 9);

    val ratio: Float get() = w.toFloat() / h.toFloat()
}

val FPS_OPTIONS = listOf(24, 30, 60)

enum class MediaType(val label: String) {
    VIDEO("Video"),
    IMAGE("Gambar"),
    AUDIO("Audio")
}

// Urutan enum harus sama dengan uniform di shader (GlPreview.kt)
enum class EffectKind(
    val label: String,
    val min: Float,
    val max: Float,
    val neutral: Float,
    val initial: Float
) {
    BRIGHTNESS("Kecerahan", -0.5f, 0.5f, 0f, 0.15f),
    CONTRAST("Kontras", 0.5f, 2f, 1f, 1.3f),
    SATURATION("Saturasi", 0f, 2f, 1f, 1.4f),
    WARMTH("Kehangatan", -1f, 1f, 0f, 0.4f),
    VIGNETTE("Vignette", 0f, 1f, 0f, 0.5f),
    GRAYSCALE("Hitam putih", 0f, 1f, 0f, 1f),
    INVERT("Invers", 0f, 1f, 0f, 1f),
    BLUR("Blur", 0f, 12f, 0f, 4f)
}

data class Clip(
    val id: String,
    val uri: String,
    val name: String,
    val startMs: Long,
    val inMs: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val kind: MediaType = MediaType.VIDEO,
    val muted: Boolean = false,
    val effects: Map<EffectKind, Float> = emptyMap()
) {
    val endMs: Long get() = startMs + durationMs
}

data class Layer(
    val id: String,
    val name: String,
    val type: MediaType,
    val visible: Boolean = true,
    val clips: List<Clip> = emptyList()
)

data class Project(
    val id: String,
    val title: String,
    val aspect: AspectRatio,
    val fps: Int,
    val layers: List<Layer> = emptyList(),
    val updatedAt: Long = 0L
) {
    /** Durasi mengikuti klip terjauh di timeline, bukan nilai yang di-set manual. */
    val durationMs: Long get() = layers.flatMap { it.clips }.maxOfOrNull { it.endMs } ?: 0L
}
