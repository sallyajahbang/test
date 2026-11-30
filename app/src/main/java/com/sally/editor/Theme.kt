package com.sally.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

object Palette {
    val Bg = Color(0xFF0D0E12)
    val Panel = Color(0xFF16171E)
    val Card = Color(0xFF1E2029)
    val Stroke = Color(0xFF2A2C38)
    val Accent = Color(0xFFFF7A4D)
    val Text = Color(0xFFF2F3F7)
    val Muted = Color(0xFF8B90A3)
    val Danger = Color(0xFFFF5C6C)
    val LayerColors = listOf(
        Color(0xFF5B8DEF),
        Color(0xFFB47CFF),
        Color(0xFF4FD1C5),
        Color(0xFFFFB347),
        Color(0xFFFF7A9C)
    )
}

@Composable
fun SallyTheme(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Palette.Bg)) { content() }
}
