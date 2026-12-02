package com.sally.gallery.kit.motion

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sally.gallery.kit.Kit

/**
 * Bar progres. Isinya bergerak halus mengikuti nilai baru.
 * Kalau [fraction] null, otomatis berganti menjadi [KitLoadingBar] (tidak tahu progresnya).
 */
@Composable
fun KitProgressBar(
    fraction: Float?,
    modifier: Modifier = Modifier,
    height: Dp = 4.dp,
) {
    if (fraction == null) {
        KitLoadingBar(modifier, height)
    } else {
        val shown by animateFloatAsState(
            targetValue = fraction.coerceIn(0f, 1f),
            animationSpec = KitMotion.follow,
            label = "progress-fill",
        )
        Box(
            modifier
                .fillMaxWidth()
                .height(height)
                .clip(CircleShape)
                .background(Kit.colors.surfaceHigh),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(shown)
                    .fillMaxHeight()
                    .background(Kit.colors.accent),
            )
        }
    }
}

/**
 * Loading bar tanpa nilai pasti: segmen berwarna meluncur dari kiri ke kanan terus-menerus.
 */
@Composable
fun KitLoadingBar(
    modifier: Modifier = Modifier,
    height: Dp = 4.dp,
) {
    val transition = rememberInfiniteTransition(label = "loading-bar")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "loading-bar-phase",
    )
    val track = Kit.colors.surfaceHigh
    val accent = Kit.colors.accent

    Canvas(modifier.fillMaxWidth().height(height)) {
        val radius = CornerRadius(size.height / 2f)
        drawRoundRect(color = track, cornerRadius = radius)

        // Segmen masuk dari luar kiri, keluar di kanan. Bagian yang di luar batas dipotong manual.
        val segment = size.width * 0.3f
        val left = -segment + (size.width + segment) * phase
        val drawLeft = left.coerceAtLeast(0f)
        val drawRight = (left + segment).coerceAtMost(size.width)
        if (drawRight > drawLeft) {
            drawRoundRect(
                color = accent,
                topLeft = Offset(drawLeft, 0f),
                size = Size(drawRight - drawLeft, size.height),
                cornerRadius = radius,
            )
        }
    }
}

/**
 * Slider horizontal: ketuk atau seret. Nilai 0..1.
 * Saat diseret, thumb membesar dan isian mengikuti jari tanpa jeda.
 * Saat tidak diseret, isian meluncur halus ke nilai baru (misalnya posisi video yang berjalan).
 */
@Composable
fun KitSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var width by remember { mutableFloatStateOf(1f) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val latestChange by rememberUpdatedState(onValueChange)

    val dragging = dragFraction != null
    val animated by animateFloatAsState(
        targetValue = value.coerceIn(0f, 1f),
        animationSpec = if (dragging) KitMotion.instant else KitMotion.follow,
        label = "slider-value",
    )
    val shown = dragFraction ?: animated
    val thumbScale by animateFloatAsState(
        targetValue = if (dragging) 1.35f else 1f,
        animationSpec = KitMotion.thumb,
        label = "slider-thumb",
    )
    val accent = Kit.colors.accent

    fun fractionAt(x: Float): Float = (x / width).coerceIn(0f, 1f)

    Box(
        modifier
            .fillMaxWidth()
            .height(24.dp)
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { offset -> latestChange(fractionAt(offset.x)) })
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val f = fractionAt(offset.x)
                        dragFraction = f
                        latestChange(f)
                    },
                    onDragEnd = { dragFraction = null },
                    onDragCancel = { dragFraction = null },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val f = fractionAt(change.position.x)
                        dragFraction = f
                        latestChange(f)
                    },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        // Jalur kosong.
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(Color(0x40FFFFFF)),
        )
        // Isian.
        Box(
            Modifier
                .fillMaxWidth(shown)
                .height(4.dp)
                .clip(CircleShape)
                .background(accent),
        )
        // Thumb di ujung isian.
        Box(
            Modifier
                .fillMaxWidth(shown)
                .fillMaxHeight(),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Box(
                Modifier
                    .size(14.dp)
                    .graphicsLayer {
                        scaleX = thumbScale
                        scaleY = thumbScale
                    }
                    .clip(CircleShape)
                    .background(Kit.colors.text),
            )
        }
    }
}
