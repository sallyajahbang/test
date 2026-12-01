package com.sally.gallery.kit

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sally.gallery.kit.blur.ChamferShape
import com.sally.gallery.kit.blur.blurBackdrop

/** Teks dengan gaya dan warna dari Kit. Tidak memakai Text dari Material. */
@Composable
fun KitText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.copy(color = color),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun KitButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    // Ripple klik di-clip ke bentuk miring yang sama dengan blur.
    Box(
        modifier
            .blurBackdrop(Kit.radius, tint = Kit.colors.accent.copy(alpha = 0.55f))
            .clip(ChamferShape(Kit.radius))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        KitText(text, Kit.type.label, Kit.colors.onAccent)
    }
}

@Composable
fun KitGhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .blurBackdrop(Kit.radius, tint = Kit.colors.surfaceHigh.copy(alpha = 0.5f))
            .clip(ChamferShape(Kit.radius))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        KitText(text, Kit.type.label, Kit.colors.text)
    }
}

@Composable
fun KitChip(text: String, onClick: () -> Unit) {
    // Chip tidak diblur. Blur ada di container popup saran, bukan di setiap chip.
    Box(
        Modifier
            .clip(CircleShape)
            .background(Kit.colors.surfaceHigh.copy(alpha = 0.6f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        KitText(text, Kit.type.caption, Kit.colors.text)
    }
}

@Composable
fun KitIconButton(
    glyph: Glyph,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color? = null,
) {
    val color = tint ?: Kit.colors.text
    Box(
        modifier
            .size(40.dp)
            .blurBackdrop(20.dp, tint = Kit.colors.surfaceHigh.copy(alpha = 0.5f), circle = true)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        KitGlyph(glyph, color, Modifier.size(20.dp))
    }
}

@Composable
fun KitSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .blurBackdrop(Kit.radius, tint = Kit.colors.surfaceHigh.copy(alpha = 0.45f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KitGlyph(Glyph.SEARCH, Kit.colors.textMuted, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                KitText("Cari tag, contoh: landscape", Kit.type.body, Kit.colors.textMuted)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = Kit.type.body.copy(color = Kit.colors.text),
                cursorBrush = SolidColor(Kit.colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            KitGlyph(Glyph.CLOSE, Kit.colors.textMuted, Modifier.size(16.dp).clickable(onClick = onClear))
        }
    }
}

/** Dialog buatan sendiri: panel gelap dengan judul dan dua tombol. */
@Composable
fun KitDialog(
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        // Latar belakang hanya di-dim, tidak diblur. Ketuk di luar panel untuk menutup.
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x66000000))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .fillMaxWidth(0.9f)
                    .blurBackdrop(20.dp, tint = Kit.colors.surface.copy(alpha = 0.6f))
                    .clickable(onClick = {})
                    .padding(20.dp),
            ) {
                KitText(title, Kit.type.title, Kit.colors.text)
                Spacer(Modifier.height(8.dp))
                content()
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KitGhostButton("Batal", onDismiss)
                    Spacer(Modifier.width(8.dp))
                    KitButton(confirmText, onConfirm)
                }
            }
        }
    }
}

@Composable
fun KitRadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(20.dp)
                .border(2.dp, if (selected) Kit.colors.accent else Kit.colors.textMuted, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Kit.colors.accent))
            }
        }
        Spacer(Modifier.width(12.dp))
        KitText(label, Kit.type.body, Kit.colors.text)
    }
}

/** Indikator loading: lingkaran blur dengan busur yang berputar. */
@Composable
fun KitSpinner(modifier: Modifier = Modifier.size(28.dp)) {
    val transition = rememberInfiniteTransition(label = "spinner")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(animation = tween(900, easing = LinearEasing)),
        label = "spinner-angle",
    )
    val color = Kit.colors.accent
    Box(
        modifier.blurBackdrop(lens = 0.dp, tint = Kit.colors.surface.copy(alpha = 0.45f), circle = true),
    ) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val inset = size.minDimension * 0.08f
            rotate(angle) {
                drawArc(
                    color = color,
                    startAngle = 0f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - 2 * inset, size.height - 2 * inset),
                    style = Stroke(width = size.minDimension * 0.12f, cap = StrokeCap.Round),
                )
            }
        }
    }
}

/** Placeholder berdenyut, dipakai saat gambar atau video belum siap. */
@Composable
fun KitPlaceholder(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "placeholder")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.7f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "placeholder-alpha",
    )
    Box(modifier.background(Kit.colors.surfaceHigh.copy(alpha = alpha)))
}
