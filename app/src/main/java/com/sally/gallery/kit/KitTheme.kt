package com.sally.gallery.kit

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import com.sally.gallery.kit.blur.BlurSource
import com.sally.gallery.kit.blur.LocalBlurSource
import com.sally.gallery.kit.blur.rememberBlurSource
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Palet warna Kit. Semua warna UI diambil dari sini, tidak ada Material. */
data class KitColors(
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val accent: Color,
    val onAccent: Color,
    val text: Color,
    val textMuted: Color,
    val danger: Color,
)

data class KitTypography(
    val title: TextStyle,
    val body: TextStyle,
    val label: TextStyle,
    val caption: TextStyle,
)

private val defaultColors = KitColors(
    background = Color(0xFF0D0E12),
    surface = Color(0xFF16181E),
    surfaceHigh = Color(0xFF22252E),
    accent = Color(0xFF7CE0C3),
    onAccent = Color(0xFF0D0E12),
    text = Color(0xFFF2F3F7),
    textMuted = Color(0xFF8A8F9C),
    danger = Color(0xFFFF6B6B),
)

private val defaultTypography = KitTypography(
    title = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold),
    body = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal),
    label = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
    caption = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal),
)

private val LocalKitColors = staticCompositionLocalOf { defaultColors }
private val LocalKitTypography = staticCompositionLocalOf { defaultTypography }

/** Akses token desain: Kit.colors, Kit.type, Kit.radius. */
object Kit {
    val colors: KitColors
        @Composable get() = LocalKitColors.current

    val type: KitTypography
        @Composable get() = LocalKitTypography.current

    val radius: Dp = 14.dp
}

@Composable
fun KitTheme(content: @Composable () -> Unit) {
    val blur = rememberBlurSource()
    CompositionLocalProvider(
        LocalKitColors provides defaultColors,
        LocalKitTypography provides defaultTypography,
        LocalBlurSource provides blur,
    ) {
        BlurSource(blur, Modifier.fillMaxSize()) {
            content()
        }
    }
}
