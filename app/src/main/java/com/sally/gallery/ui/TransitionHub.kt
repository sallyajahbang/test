package com.sally.gallery.ui

import androidx.compose.ui.geometry.Rect

/**
 * Posisi thumbnail yang diklik (koordinat window).
 * Dipakai layar Lihat untuk animasi membesar dari posisi thumbnail.
 */
object TransitionHub {
    private var sourceId: Long = -1L
    private var sourceBounds: Rect? = null

    fun setSource(id: Long, bounds: Rect) {
        sourceId = id
        sourceBounds = bounds
    }

    fun takeFor(id: Long): Rect? = if (sourceId == id) sourceBounds else null
}
