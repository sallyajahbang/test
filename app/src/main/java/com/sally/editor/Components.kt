package com.sally.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class IconKind {
    BACK, PLAY, PAUSE, SKIP_START, TRIM, DUPLICATE, DELETE, EFFECT, ADD,
    IMAGE, VIDEO, AUDIO, EYE, EYE_OFF, UP, DOWN, CLOSE, PENCIL, SPEAKER, MUTE, EXTRACT, EXPORT
}

fun iconFor(type: MediaType): IconKind = when (type) {
    MediaType.VIDEO -> IconKind.VIDEO
    MediaType.IMAGE -> IconKind.IMAGE
    MediaType.AUDIO -> IconKind.AUDIO
}

@Composable
fun Txt(
    text: String,
    modifier: Modifier = Modifier,
    size: Int = 14,
    color: Color = Palette.Text,
    bold: Boolean = false,
    maxLines: Int = Int.MAX_VALUE
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontSize = size.sp,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis
    )
}

/** Ikon custom yang digambar sendiri dengan Canvas (skala dari grid 24x24). */
@Composable
fun Ico(
    kind: IconKind,
    tint: Color = Palette.Text,
    size: Dp = 24.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier.size(size)) { drawIcon(kind, tint) }
}

private fun DrawScope.drawIcon(kind: IconKind, tint: Color) {
    val s = size.minDimension / 24f
    val thin = Stroke(width = 2f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val fill: DrawStyle = Fill

    fun pt(x: Float, y: Float) = Offset(x * s, y * s)

    // Jalur dari pasangan koordinat x, y
    fun line(vararg v: Float, closed: Boolean = false): Path = Path().apply {
        var i = 0
        while (i < v.size) {
            if (i == 0) moveTo(v[0] * s, v[1] * s) else lineTo(v[i] * s, v[i + 1] * s)
            i += 2
        }
        if (closed) close()
    }

    fun box(x: Float, y: Float, w: Float, h: Float, r: Float, style: DrawStyle) {
        drawRoundRect(
            color = tint,
            topLeft = pt(x, y),
            size = Size(w * s, h * s),
            cornerRadius = CornerRadius(r * s),
            style = style
        )
    }

    fun dot(x: Float, y: Float, r: Float, style: DrawStyle) {
        drawCircle(color = tint, radius = r * s, center = pt(x, y), style = style)
    }

    fun speakerBody() {
        drawPath(line(3f, 9f, 7f, 9f, 12f, 5f, 12f, 19f, 7f, 15f, 3f, 15f, closed = true), tint, style = thin)
    }

    when (kind) {
        IconKind.BACK -> {
            drawPath(line(4f, 12f, 20f, 12f), tint, style = thin)
            drawPath(line(11f, 5f, 4f, 12f, 11f, 19f), tint, style = thin)
        }
        IconKind.PLAY -> drawPath(line(7f, 4f, 20f, 12f, 7f, 20f, closed = true), tint, style = fill)
        IconKind.PAUSE -> {
            box(6f, 4f, 4f, 16f, 1f, fill)
            box(14f, 4f, 4f, 16f, 1f, fill)
        }
        IconKind.SKIP_START -> {
            box(4f, 5f, 2.5f, 14f, 1f, fill)
            drawPath(line(18f, 5f, 18f, 19f, 8f, 12f, closed = true), tint, style = fill)
        }
        IconKind.TRIM -> {
            dot(6f, 6.5f, 2.8f, thin)
            dot(6f, 17.5f, 2.8f, thin)
            drawPath(line(8.5f, 8.5f, 20f, 19f), tint, style = thin)
            drawPath(line(8.5f, 15.5f, 20f, 5f), tint, style = thin)
        }
        IconKind.DUPLICATE -> {
            box(3f, 3f, 12f, 12f, 2f, thin)
            box(9f, 9f, 12f, 12f, 2f, thin)
        }
        IconKind.DELETE -> {
            drawPath(line(4f, 6f, 20f, 6f), tint, style = thin)
            drawPath(line(9f, 6f, 9f, 3f, 15f, 3f, 15f, 6f), tint, style = thin)
            box(6f, 8f, 12f, 13f, 2f, thin)
        }
        IconKind.EFFECT -> drawPath(
            line(12f, 2f, 14f, 10f, 22f, 12f, 14f, 14f, 12f, 22f, 10f, 14f, 2f, 12f, 10f, 10f, closed = true),
            tint,
            style = fill
        )
        IconKind.ADD -> {
            drawPath(line(12f, 5f, 12f, 19f), tint, style = thin)
            drawPath(line(5f, 12f, 19f, 12f), tint, style = thin)
        }
        IconKind.IMAGE -> {
            box(3f, 4f, 18f, 16f, 3f, thin)
            drawPath(line(5f, 18f, 10f, 12f, 13f, 15f, 15f, 13f, 19f, 18f), tint, style = thin)
            dot(16f, 9f, 1.6f, fill)
        }
        IconKind.VIDEO -> {
            box(3f, 6f, 13f, 12f, 2.5f, thin)
            drawPath(line(16f, 10f, 21f, 7f, 21f, 17f, 16f, 14f, closed = true), tint, style = thin)
        }
        IconKind.AUDIO -> {
            dot(7f, 17f, 3f, fill)
            dot(17f, 15f, 3f, fill)
            drawPath(line(10f, 17f, 10f, 5f, 20f, 3f, 20f, 15f), tint, style = thin)
        }
        IconKind.EYE, IconKind.EYE_OFF -> {
            val eye = Path().apply {
                moveTo(2f * s, 12f * s)
                quadraticBezierTo(12f * s, 3f * s, 22f * s, 12f * s)
                quadraticBezierTo(12f * s, 21f * s, 2f * s, 12f * s)
                close()
            }
            drawPath(eye, tint, style = thin)
            dot(12f, 12f, 3f, fill)
            if (kind == IconKind.EYE_OFF) drawPath(line(4f, 4f, 20f, 20f), tint, style = thin)
        }
        IconKind.UP -> drawPath(line(6f, 15f, 12f, 9f, 18f, 15f), tint, style = thin)
        IconKind.DOWN -> drawPath(line(6f, 9f, 12f, 15f, 18f, 9f), tint, style = thin)
        IconKind.CLOSE -> {
            drawPath(line(6f, 6f, 18f, 18f), tint, style = thin)
            drawPath(line(18f, 6f, 6f, 18f), tint, style = thin)
        }
        IconKind.PENCIL -> {
            drawPath(line(4f, 20f, 5f, 15f, 15f, 5f, 19f, 9f, 9f, 19f, closed = true), tint, style = thin)
            drawPath(line(13f, 7f, 17f, 11f), tint, style = thin)
        }
        IconKind.SPEAKER -> {
            speakerBody()
            drawPath(line(15.5f, 9f, 18f, 12f, 15.5f, 15f), tint, style = thin)
        }
        IconKind.MUTE -> {
            speakerBody()
            drawPath(line(16f, 9f, 21f, 15f), tint, style = thin)
            drawPath(line(21f, 9f, 16f, 15f), tint, style = thin)
        }
        IconKind.EXPORT -> {
            drawPath(line(4f, 14f, 4f, 20f, 20f, 20f, 20f, 14f), tint, style = thin)
            drawPath(line(12f, 3f, 12f, 14f), tint, style = thin)
            drawPath(line(7f, 8f, 12f, 3f, 17f, 8f), tint, style = thin)
        }
        IconKind.EXTRACT -> {
            drawPath(line(5f, 9f, 5f, 15f), tint, style = thin)
            drawPath(line(9f, 6f, 9f, 18f), tint, style = thin)
            drawPath(line(13f, 3f, 13f, 21f), tint, style = thin)
            drawPath(line(17f, 8f, 17f, 16f), tint, style = thin)
        }
    }
}

@Composable
fun TextAction(text: String, primary: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Txt(text, size = 15, bold = true, color = if (primary) Palette.Accent else Palette.Muted)
    }
}

/** Tombol bawah editor: ikon + label kecil, tanpa background. */
@Composable
fun ToolItem(
    icon: IconKind,
    label: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier
            .alpha(if (enabled) 1f else 0.35f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Ico(kind = icon, tint = Palette.Text, size = 22.dp)
        Txt(label, size = 10, color = Palette.Muted, maxLines = 1)
    }
}

@Composable
fun ChipButton(text: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .border(1.dp, if (active) Palette.Accent else Palette.Stroke, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Txt(text, size = 13, bold = active, color = if (active) Palette.Accent else Palette.Text)
    }
}

@Composable
fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { opt ->
            ChipButton(text = label(opt), active = opt == selected, onClick = { onSelect(opt) })
        }
    }
}

@Composable
fun TextInput(value: String, onValueChange: (String) -> Unit, hint: String) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(color = Palette.Text, fontSize = 16.sp),
        cursorBrush = SolidColor(Palette.Accent),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Palette.Card)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Txt(hint, size = 16, color = Palette.Muted)
                inner()
            }
        }
    )
}

@Composable
fun DialogCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Palette.Panel.copy(alpha = 0.92f))
            .padding(20.dp),
        content = content
    )
}

/** Panel bawah untuk menu (efek, tambah media) di atas backdrop blur. */
@Composable
fun SheetScaffold(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val backdrop = LocalBlurBackdrop.current.image
    Box(Modifier.fillMaxSize().clickable(onClick = onClose)) {
        if (backdrop != null) {
            Image(
                bitmap = backdrop,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(Modifier.fillMaxSize().background(Palette.Bg.copy(alpha = if (backdrop != null) 0.35f else 0.5f)))
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(Palette.Panel.copy(alpha = 0.92f))
                .clickable(onClick = {})
                .navigationBarsPadding()
                .padding(20.dp),
            content = content
        )
    }
}

@Composable
fun ValueSlider(value: Float, min: Float, max: Float, onChange: (Float) -> Unit) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    val frac = ((value - min) / (max - min)).coerceIn(0f, 1f)
    val fromX: (Float) -> Float = { x -> min + (x / widthPx).coerceIn(0f, 1f) * (max - min) }

    Row(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .onSizeChanged { widthPx = it.width.toFloat() }
            .pointerInput(min, max) {
                detectTapGestures(onTap = { onChange(fromX(it.x)) })
            }
            .pointerInput(min, max) {
                detectDragGestures(
                    onDragStart = { onChange(fromX(it.x)) },
                    onDrag = { change, _ ->
                        change.consume()
                        onChange(fromX(change.position.x))
                    }
                )
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(maxOf(frac, 0.001f)).height(3.dp).background(Palette.Accent))
        Box(Modifier.size(14.dp).clip(CircleShape).background(Palette.Text))
        Box(Modifier.weight(maxOf(1f - frac, 0.001f)).height(3.dp).background(Palette.Stroke))
    }
}

fun formatTime(ms: Long): String {
    val total = ms.coerceAtLeast(0L)
    val m = total / 60000L
    val s = (total / 1000L) % 60L
    val cs = (total % 1000L) / 10L
    return "%02d:%02d.%02d".format(m, s, cs)
}
