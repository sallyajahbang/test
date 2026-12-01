package com.sally.gallery.kit.blur

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.renderscript.Allocation
import android.renderscript.Element
import android.renderscript.RenderScript
import android.renderscript.ScriptIntrinsicBlur
import android.view.View
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/*
 * Library blur buatan sendiri untuk Android 10 (API 29).
 *
 * Cara kerja:
 * 1. Tiap frame, seluruh tampilan utama digambar ulang ke bitmap berukuran 1/4.
 *    Komponen blur tidak ikut digambar (flag recording), supaya blur tidak menumpuk.
 * 2. Bitmap kecil itu di-blur dengan RenderScript (ScriptIntrinsicBlur).
 * 3. Komponen dengan Modifier.blurBackdrop menggambar bagian hasil blur di bawahnya,
 *    diperbesar sedikit di tepi supaya sudut terlihat melengkung (efek lensa).
 *
 * RenderEffect tidak tersedia di API 29, jadi blur dilakukan lewat snapshot.
 * Snapshot hanya diambil selama ada komponen blur yang tampil.
 */

// Lebih kecil dan radius lebih rendah = lebih ringan dan blur lebih halus.
private const val DOWNSCALE = 6
private const val MAX_RADIUS = 10f

// Snapshot diambil tiap N frame. Angka 2 berarti 30 fps, cukup untuk latar yang diam.
private const val CAPTURE_EVERY_N_FRAMES = 2

internal class BlurEngine(context: Context) {
    private val rs = RenderScript.create(context)
    private val script = ScriptIntrinsicBlur.create(rs, Element.U8_4(rs))
    private var target: Bitmap? = null
    private var inAlloc: Allocation? = null
    private var outAlloc: Allocation? = null

    /** Bitmap sasaran gambar, dipakai ulang selama ukurannya tidak berubah. */
    fun target(width: Int, height: Int): Bitmap {
        target?.takeIf { it.width == width && it.height == height }?.let { return it }
        inAlloc?.destroy()
        outAlloc?.destroy()
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val input = Allocation.createFromBitmap(rs, bmp)
        target = bmp
        inAlloc = input
        outAlloc = Allocation.createTyped(rs, input.type)
        return bmp
    }

    fun blur(radius: Float): Bitmap {
        val input = inAlloc ?: error("target belum dibuat")
        val output = outAlloc ?: error("target belum dibuat")
        val src = target ?: error("target belum dibuat")
        input.copyFrom(src)
        script.setRadius(radius.coerceIn(0.1f, MAX_RADIUS))
        script.setInput(input)
        script.forEach(output)
        // Bitmap baru tiap frame supaya Compose tidak membaca buffer yang sedang ditulis.
        val result = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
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

    /** Jumlah komponen blur yang sedang tampil. Nol berarti snapshot berhenti. */
    var consumers by mutableIntStateOf(0)

    /** Dinaikkan tiap frame saat snapshot aktif, dipakai untuk memicu gambar ulang. */
    var tick by mutableLongStateOf(0L)

    /** 0..1. Dipakai untuk animasi kemunculan blur. */
    var strength by mutableFloatStateOf(1f)

    internal val scale: Float get() = 1f / DOWNSCALE

    /** Menggambar ulang tampilan utama ke snapshot blur. Komponen blur dilewati. */
    internal fun capture(view: View) {
        val w = view.width / DOWNSCALE
        val h = view.height / DOWNSCALE
        if (w <= 0 || h <= 0) return
        // Gagal menangkap blur tidak boleh menutup app. Efeknya hanya hilang untuk frame ini.
        try {
            val target = engine.target(w, h)
            target.eraseColor(0)
            recording = true
            try {
                val canvas = Canvas(target)
                canvas.scale(1f / DOWNSCALE, 1f / DOWNSCALE)
                view.draw(canvas)
            } finally {
                recording = false
            }
            snapshot = engine.blur(MAX_RADIUS).asImageBitmap()
        } catch (e: Exception) {
            android.util.Log.w("SallyBlur", "Snapshot blur dilewati", e)
            snapshot = null
        }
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
    val view = LocalView.current

    // Selama ada komponen blur, snapshot diambil tiap frame dan layar digambar ulang.
    LaunchedEffect(state, view) {
        snapshotFlow { state.consumers > 0 }.collectLatest { active ->
            if (active) {
                var frame = 0
                while (true) {
                    withFrameNanos {
                        if (frame++ % CAPTURE_EVERY_N_FRAMES == 0) {
                            state.capture(view)
                            state.tick++
                        }
                    }
                }
            }
        }
    }
    DisposableEffect(state) {
        onDispose { state.release() }
    }

    Box(
        modifier.onGloballyPositioned { state.rootOnScreen = view.screenOffset() },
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
 * @param circle kalau true, sudut dibuat setengah lebar/tinggi terkecil (lingkaran atau kapsul)
 */
@Composable
fun Modifier.blurBackdrop(
    cornerRadius: Dp = 14.dp,
    lens: Dp = 10.dp,
    tint: Color = Color(0x2EFFFFFF),
    circle: Boolean = false,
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

            // Posisi komponen dalam koordinat layar utama, supaya cocok dengan snapshot
            // walau komponen ada di jendela Dialog.
            val dx = (origin.x - source.rootOnScreen.x).toFloat()
            val dy = (origin.y - source.rootOnScreen.y).toFloat()
            val k = source.scale

            val left = ((bounds.left + dx + lensPx) * k).roundToInt().coerceIn(0, snap.width - 1)
            val top = ((bounds.top + dy + lensPx) * k).roundToInt().coerceIn(0, snap.height - 1)
            val srcW = ((size.width - 2 * lensPx) * k).roundToInt().coerceIn(1, snap.width - left)
            val srcH = ((size.height - 2 * lensPx) * k).roundToInt().coerceIn(1, snap.height - top)

            // Sudut dimiringkan (chamfer). Lingkaran tetap bulat.
            val path = if (circle) {
                Path().apply { addOval(Rect(0f, 0f, size.width, size.height)) }
            } else {
                chamferPath(size.width, size.height, radiusPx)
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

/** Path persegi dengan keempat sudut dipotong miring sepanjang [cut] px. */
fun chamferPath(width: Float, height: Float, cut: Float): Path {
    val c = cut.coerceIn(0f, minOf(width, height) / 2f)
    return Path().apply {
        moveTo(c, 0f)
        lineTo(width - c, 0f)
        lineTo(width, c)
        lineTo(width, height - c)
        lineTo(width - c, height)
        lineTo(c, height)
        lineTo(0f, height - c)
        lineTo(0f, c)
        close()
    }
}

/** Shape miring untuk clip dan ripple klik, supaya sama dengan efek blur di belakangnya. */
class ChamferShape(private val cut: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val c = with(density) { cut.toPx() }
        return Outline.Generic(chamferPath(size.width, size.height, c))
    }
}

private fun View.screenOffset(): IntOffset {
    val loc = IntArray(2)
    getLocationOnScreen(loc)
    return IntOffset(loc[0], loc[1])
}
