package com.sally.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

object Palette {
    val Bg = Color(0xFF0F1013)
    val Timeline = Color(0xFF141519)
    val Panel = Color(0xFF1A1B20)
    val Card = Color(0xFF24252B)
    val Stroke = Color(0xFF33343B)
    val Accent = Color(0xFF4C9BFF)
    val Text = Color(0xFFF2F3F7)
    val Muted = Color(0xFF8B8E99)
    val Danger = Color(0xFFFF5C6C)
    val LayerColors = listOf(
        Color(0xFF4C9BFF),
        Color(0xFFA67CFF),
        Color(0xFF3FD0A4),
        Color(0xFFFFB74D),
        Color(0xFFFF7AA2)
    )
}

@Composable
fun SallyTheme(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Palette.Bg)) { content() }
}
