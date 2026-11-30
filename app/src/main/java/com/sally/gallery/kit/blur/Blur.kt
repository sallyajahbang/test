package com.sally.gallery.kit.blur

import android.content.Context
import android.graphics.Bitmap
import android.renderscript.Allocation
import android.renderscript.Element
import android.renderscript.RenderScript
import android.renderscript.ScriptIntrinsicBlur
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toImageBitmap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/*
 * Library blur buatan sendiri untuk Android 10 (API 29).
 *
 * Cara kerja:
 * 1. BlurSource merekam seluruh layar utama ke GraphicsLayer tiap frame.
 *    Komponen blur tidak ikut direkam, supaya blur tidak menumpuk.
 * 2. Hasil rekaman diperkecil 1/4 lalu di-blur dengan RenderScript (ScriptIntrinsicBlur).
 * 3. Komponen dengan Modifier.blurBackdrop menggambar bagian snapshot di bawahnya,
 *    diperbesar sedikit di tepi supaya sudut terlihat melengkung (efek lensa).
 *
 * Catatan: RenderEffect tidak tersedia di API 29, jadi blur dilakukan lewat snapshot.
 * Kalau tidak ada komponen blur yang tampil, rekaman dihentikan.
 */

private const val DOWNSCALE = 4
private const val MAX_RADIUS = 25f

internal class BlurEngine(context: Context) {
    private val rs = RenderScript.create(context)
    private val script = ScriptIntrinsicBlur.create(rs, Element.U8_4(rs))
    private var smallBitmap: Bitmap? = null
    private var inAlloc: Allocation? = null
    private var outAlloc: Allocation? = null

    fun blur(source: Bitmap, radius: Float): Bitmap {
        val w = (source.width / DOWNSCALE).coerceAtLeast(1)
        val h = (source.height / DOWNSCALE).coerceAtLeast(1)

        val small = smallBitmap?.takeIf { it.width == w && it.height == h } ?: run {
            inAlloc?.destroy()
            outAlloc?.destroy()
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val input = Allocation.createFromBitmap(rs, bmp)
            smallBitmap = bmp
            inAlloc = input
            outAlloc = Allocation.createTyped(rs, input.type)
            bmp
        }

        android.graphics.Canvas(small).drawBitmap(
            source,
            null,
            android.graphics.Rect(0, 0, w, h),
            null,
        )

        val input = inAlloc ?: return small
        val output = outAlloc ?: return small
        input.copyFrom(small)
        script.setRadius(radius.coerceIn(0.1f, MAX_RADIUS))
        script.setInput(input)
        script.forEach(output)

        // Bitmap baru tiap frame supaya Compose tidak membaca buffer yang sedang ditulis.
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        output.copyTo(result)
        return result
    }

    fun destroy() {
        inAlloc?.destroy()
        outAlloc?.destroy()
        script.destroy()
        rs.destroy()
    }
}

class BlurSourceState internal constructor(context: Context) {
    private val engine = BlurEngine(context)

    internal var snapshot: ImageBitmap? = null
    internal var recording = false
    internal var rootOnScreen: IntOffset = IntOffset.Zero

    /** Jumlah komponen blur yang sedang tampil. Nol berarti rekaman berhenti. */
    var consumers by mutableIntStateOf(0)

    /** Dinaikkan tiap frame saat rekaman aktif, dipakai untuk memicu gambar ulang. */
    var tick by mutableLongStateOf(0L)

    /** 0..1. Dipakai untuk animasi kemunculan blur. */
    var strength by mutableFloatStateOf(1f)

    internal val scale: Float get() = 1f / DOWNSCALE

    internal fun capture(layer: ImageBitmap) {
        snapshot = engine.blur(layer.asAndroidBitmap(), MAX_RADIUS).asImageBitmap()
    }

    internal fun release() = engine.destroy()
}

val LocalBlurSource = compositionLocalOf<BlurSourceState> {
    error("BlurSource belum dipasang. Bungkus UI dengan KitTheme.")
}

@Composable
fun rememberBlurSource(): BlurSourceState {
    val context = LocalContext.current.applicationContext
    return remember(context) { BlurSourceState(context) }
}

@Composable
fun BlurSource(
    state: BlurSourceState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val layer: GraphicsLayer = rememberGraphicsLayer()
    val view = LocalView.current

    // Selama ada komponen blur, tick naik tiap frame sehingga layar digambar ulang.
    LaunchedEffect(state) {
        snapshotFlow { state.consumers > 0 }.collectLatest { active ->
            if (active) {
                while (true) {
                    withFrameNanos { state.tick++ }
                }
            }
        }
    }
    DisposableEffect(state) {
        onDispose { state.release() }
    }

    Box(
        modifier
            .onGloballyPositioned { state.rootOnScreen = view.screenOffset() }
            .drawWithContent {
                @Suppress("UNUSED_VARIABLE")
                val frame = state.tick
                if (state.consumers > 0) {
                    state.recording = true
                    layer.record { this@drawWithContent.drawContent() }
                    state.recording = false
                    state.capture(layer.toImageBitmap())
                }
                drawContent()
            },
    ) {
        content()
    }
}

/**
 * Efek blur untuk komponen. Menggambar bagian snapshot di bawah komponen
 * dengan tepi yang sedikit diperbesar (distorsi lensa di sudut), lalu tint dan kilau tepi.
 *
 * @param cornerRadius radius sudut komponen
 * @param lens seberapa besar tepi diperbesar untuk efek distorsi
 * @param tint warna tipis di atas blur
 */
@Composable
fun Modifier.blurBackdrop(
    cornerRadius: Dp = 14.dp,
    lens: Dp = 10.dp,
    tint: Color = Color(0x2EFFFFFF),
): Modifier {
    val source = LocalBlurSource.current
    val view = LocalView.current
    val density = LocalDensity.current
    val radiusPx = with(density) { cornerRadius.toPx() }
    val lensPx = with(density) { lens.toPx() }
    val strokePx = with(density) { 1.dp.toPx() }

    var bounds by remember { mutableStateOf(Rect.Zero) }
    var origin by remember { mutableStateOf(IntOffset.Zero) }

    DisposableEffect(source) {
        source.consumers++
        onDispose { source.consumers-- }
    }

    return this
        .onGloballyPositioned {
            bounds = it.boundsInWindow()
            origin = view.screenOffset()
        }
        .drawBehind {
            @Suppress("UNUSED_VARIABLE")
            val frame = source.tick
            if (source.recording) return@drawBehind
            val snap = source.snapshot ?: return@drawBehind
            val alpha = source.strength.coerceIn(0f, 1f)
            if (alpha <= 0f) return@drawBehind

            // Posisi komponen di koordinat layar utama, supaya cocok dengan snapshot
            // walau komponen ada di jendela Dialog.
            val dx = (origin.x - source.rootOnScreen.x).toFloat()
            val dy = (origin.y - source.rootOnScreen.y).toFloat()
            val k = source.scale

            val left = ((bounds.left + dx + lensPx) * k).roundToInt().coerceIn(0, snap.width - 1)
            val top = ((bounds.top + dy + lensPx) * k).roundToInt().coerceIn(0, snap.height - 1)
            val srcW = ((size.width - 2 * lensPx) * k).roundToInt().coerceIn(1, snap.width - left)
            val srcH = ((size.height - 2 * lensPx) * k).roundToInt().coerceIn(1, snap.height - top)

            val path = Path().apply {
                addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(radiusPx)))
            }
            val dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())

            clipPath(path) {
                drawImage(
                    image = snap,
                    srcOffset = IntOffset(left, top),
                    srcSize = IntSize(srcW, srcH),
                    dstSize = dstSize,
                    alpha = alpha,
                )
                drawRect(color = tint, alpha = alpha)
            }
            // Kilau di tepi, memberi kesan kaca yang melengkung.
            drawPath(
                path = path,
                brush = Brush.verticalGradient(listOf(Color(0x59FFFFFF), Color.Transparent)),
                alpha = alpha,
                style = Stroke(width = strokePx),
            )
        }
}

private fun View.screenOffset(): IntOffset {
    val loc = IntArray(2)
    getLocationOnScreen(loc)
    return IntOffset(loc[0], loc[1])
}
