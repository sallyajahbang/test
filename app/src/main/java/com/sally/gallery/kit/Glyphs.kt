package com.sally.gallery.kit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** Ikon buatan sendiri, digambar langsung dengan Canvas dalam kotak 24x24. */
enum class Glyph { SEARCH, CLOSE, PLAY, PAUSE, VOLUME_ON, VOLUME_OFF, BACK, FILTER, IMAGE, VIDEO, DOWNLOAD, FULLSCREEN, FULLSCREEN_EXIT }

@Composable
fun KitGlyph(glyph: Glyph, tint: Color, modifier: Modifier = Modifier.size(20.dp)) {
    Canvas(modifier) { drawGlyph(glyph, tint) }
}

private fun DrawScope.drawGlyph(glyph: Glyph, tint: Color) {
    val s = size.minDimension / 24f
    fun p(x: Float, y: Float) = Offset(x * s, y * s)
    val thin = 2f * s
    val round = StrokeCap.Round
    val outline = Stroke(width = thin, cap = round)

    when (glyph) {
        Glyph.SEARCH -> {
            drawCircle(color = tint, radius = 7f * s, center = p(10.5f, 10.5f), style = outline)
            drawLine(color = tint, start = p(15.5f, 15.5f), end = p(21f, 21f), strokeWidth = thin, cap = round)
        }

        Glyph.CLOSE -> {
            drawLine(color = tint, start = p(6f, 6f), end = p(18f, 18f), strokeWidth = thin, cap = round)
            drawLine(color = tint, start = p(18f, 6f), end = p(6f, 18f), strokeWidth = thin, cap = round)
        }

        Glyph.PLAY -> {
            val path = Path().apply {
                moveTo(7f * s, 4.5f * s)
                lineTo(20f * s, 12f * s)
                lineTo(7f * s, 19.5f * s)
                close()
            }
            drawPath(path, tint)
        }

        Glyph.PAUSE -> {
            drawRoundRect(tint, topLeft = p(6f, 4.5f), size = Size(4.5f * s, 15f * s), cornerRadius = CornerRadius(1.2f * s))
            drawRoundRect(tint, topLeft = p(13.5f, 4.5f), size = Size(4.5f * s, 15f * s), cornerRadius = CornerRadius(1.2f * s))
        }

        Glyph.VOLUME_ON, Glyph.VOLUME_OFF -> {
            val speaker = Path().apply {
                moveTo(3f * s, 9f * s)
                lineTo(7f * s, 9f * s)
                lineTo(12f * s, 5f * s)
                lineTo(12f * s, 19f * s)
                lineTo(7f * s, 15f * s)
                lineTo(3f * s, 15f * s)
                close()
            }
            drawPath(speaker, tint)
            if (glyph == Glyph.VOLUME_ON) {
                drawArc(
                    color = tint,
                    startAngle = -50f,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = p(12.5f, 8f),
                    size = Size(8f * s, 8f * s),
                    style = outline,
                )
            } else {
                drawLine(color = tint, start = p(16f, 9f), end = p(21f, 15f), strokeWidth = thin, cap = round)
                drawLine(color = tint, start = p(21f, 9f), end = p(16f, 15f), strokeWidth = thin, cap = round)
            }
        }

        Glyph.BACK -> {
            val chevron = Path().apply {
                moveTo(15f * s, 5f * s)
                lineTo(8f * s, 12f * s)
                lineTo(15f * s, 19f * s)
            }
            drawPath(chevron, tint, style = Stroke(width = 2.4f * s, cap = round))
        }

        Glyph.FILTER -> {
            drawLine(color = tint, start = p(4f, 6f), end = p(20f, 6f), strokeWidth = thin, cap = round)
            drawLine(color = tint, start = p(4f, 12f), end = p(20f, 12f), strokeWidth = thin, cap = round)
            drawLine(color = tint, start = p(4f, 18f), end = p(20f, 18f), strokeWidth = thin, cap = round)
            drawCircle(color = tint, radius = 2.8f * s, center = p(9f, 6f))
            drawCircle(color = tint, radius = 2.8f * s, center = p(15f, 12f))
            drawCircle(color = tint, radius = 2.8f * s, center = p(8f, 18f))
        }

        Glyph.IMAGE -> {
            drawRoundRect(
                tint,
                topLeft = p(3f, 4f),
                size = Size(18f * s, 16f * s),
                cornerRadius = CornerRadius(3f * s),
                style = outline,
            )
            val hill = Path().apply {
                moveTo(5f * s, 17f * s)
                lineTo(10f * s, 11f * s)
                lineTo(13f * s, 14f * s)
                lineTo(16f * s, 10.5f * s)
                lineTo(19f * s, 17f * s)
                close()
            }
            drawPath(hill, tint)
        }

        Glyph.DOWNLOAD -> {
            // Panah ke bawah di atas garis dasar, seperti tray unduhan.
            drawLine(color = tint, start = p(12f, 4f), end = p(12f, 15f), strokeWidth = thin, cap = round)
            val arrow = Path().apply {
                moveTo(7f * s, 11f * s)
                lineTo(12f * s, 16f * s)
                lineTo(17f * s, 11f * s)
            }
            drawPath(arrow, tint, style = Stroke(width = thin, cap = round))
            drawLine(color = tint, start = p(4f, 20f), end = p(20f, 20f), strokeWidth = thin, cap = round)
        }

        Glyph.VIDEO -> {
            drawRoundRect(
                tint,
                topLeft = p(3f, 5f),
                size = Size(18f * s, 14f * s),
                cornerRadius = CornerRadius(3f * s),
                style = outline,
            )
            val tri = Path().apply {
                moveTo(10f * s, 9f * s)
                lineTo(15f * s, 12f * s)
                lineTo(10f * s, 15f * s)
                close()
            }
            drawPath(tri, tint)
        }

        Glyph.FULLSCREEN, Glyph.FULLSCREEN_EXIT -> {
            // Empat sudut. Keluar dari tengah untuk masuk fullscreen, masuk ke tengah untuk keluar.
            val brackets = if (glyph == Glyph.FULLSCREEN) {
                listOf(
                    listOf(4f to 9f, 4f to 4f, 9f to 4f),
                    listOf(15f to 4f, 20f to 4f, 20f to 9f),
                    listOf(20f to 15f, 20f to 20f, 15f to 20f),
                    listOf(9f to 20f, 4f to 20f, 4f to 15f),
                )
            } else {
                listOf(
                    listOf(9f to 4f, 9f to 9f, 4f to 9f),
                    listOf(20f to 9f, 15f to 9f, 15f to 4f),
                    listOf(15f to 20f, 15f to 15f, 20f to 15f),
                    listOf(4f to 15f, 9f to 15f, 9f to 20f),
                )
            }
            brackets.forEach { pts ->
                val path = Path().apply {
                    moveTo(pts[0].first * s, pts[0].second * s)
                    lineTo(pts[1].first * s, pts[1].second * s)
                    lineTo(pts[2].first * s, pts[2].second * s)
                }
                drawPath(path, tint, style = Stroke(width = thin, cap = round))
            }
        }
    }
}
