package com.sally.gallery.kit.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch

/** Pegas dan durasi bersama untuk semua komponen motion Kit. Ubah di sini untuk mengatur rasa gerak. */
object KitMotion {
    /** Skala tombol saat ditekan. */
    const val PRESSED_SCALE = 0.94f

    /** Turun saat ditekan: cepat dan tegas. */
    val pressIn: AnimationSpec<Float> = tween(durationMillis = 90, easing = FastOutSlowInEasing)

    /** Naik lagi saat dilepas: sedikit memantul. */
    val pressOut: AnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    /** Nilai yang mengikuti target (progres, posisi slider) tanpa memantul. */
    val follow: AnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )

    /** Thumb slider saat membesar atau mengecil. */
    val thumb: AnimationSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    /** Langsung pindah, dipakai saat pengguna sedang menyeret. */
    val instant: AnimationSpec<Float> = snap()
}

/**
 * Efek tekan untuk elemen yang bisa diketuk: mengecil saat ditekan, memantul kembali saat dilepas.
 * Menggantikan clickable, jadi ketukan tetap terpanggil seperti biasa.
 */
fun Modifier.kitPress(onClick: () -> Unit): Modifier = composed {
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val latestClick by rememberUpdatedState(onClick)

    this
        .graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }
        .pointerInput(Unit) {
            detectTapGestures(
                onPress = {
                    scope.launch { scale.animateTo(KitMotion.PRESSED_SCALE, KitMotion.pressIn) }
                    tryAwaitRelease()
                    scope.launch { scale.animateTo(1f, KitMotion.pressOut) }
                },
                onTap = { latestClick() },
            )
        }
}
