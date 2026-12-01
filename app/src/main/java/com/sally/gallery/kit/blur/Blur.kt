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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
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
 * 1. Tiap N frame, seluruh tampilan utama digambar ke bitmap berukuran 1/6.
 *    Komponen blur tidak ikut digambar (flag recording), supaya blur tidak menumpuk.
 * 2. Bitmap kecil itu di-blur dengan RenderScript (ScriptIntrinsicBlur).
 * 3. Komponen dengan Modifier.blurBackdrop menggambar hasil blur di bawahnya dengan:
 *    - distorsi tepi bertingkat (efek liquid glass), tepi mengambil sampel dari area dalam
 *    - tint dan tekstur noise halus
 *    - kilau tepi bergradasi
 *
 * AGSL (shader per piksel) baru ada di API 33, jadi distorsi dibuat dengan lapisan clip.
 */

// Lebih kecil dan radius lebih rendah = lebih ringan dan blur lebih halus.
private const val DOWNSCALE = 6
private const val MAX_RADIUS = 10f

// Snapshot diambil tiap N frame. Angka 2 berarti 30 fps, cukup untuk latar yang diam.
private const val CAPTURE_EVERY_N_FRAMES = 2

// Jumlah lapis distorsi tepi (liquid glass). Makin banyak makin halus, tapi makin berat.
private const val GLASS_STEPS = 8

// Kekuatan noise di atas blur, 0..1.
private const val NOISE_ALPHA = 0.10f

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

    /** Dinaikkan tiap snapshot baru, dipakai untuk memicu gambar ulang. */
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

    // Selama ada komponen blur, snapshot diambil dan layar digambar ulang.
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
 * Efek liquid glass untuk komponen: blur dengan distorsi di tepi, tekstur noise,
 * dan kilau tepi. Sudut tetap bulat, atau lingkaran kalau [circle] true.
 *
 * @param cornerRadius radius sudut komponen
 * @param lens seberapa kuat tepi membengkok (distorsi)
 * @param tint warna tipis di atas blur
 * @param circle kalau true, bentuknya lingkaran atau kapsul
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

            val w = size.width
            val h = size.height
            val cornerPx = if (circle) minOf(w, h) / 2f else radiusPx
            val dstSize = IntSize(w.roundToInt(), h.roundToInt())
            val path = roundRectPath(w, h, 0f, cornerPx)

            // Liquid glass: beberapa lapis dari tepi ke pusat. Lapis tepi mengambil sampel
            // dari area yang lebih ke dalam (diperbesar), jadi pinggir terlihat membengkok.
            // Lapis berikutnya menimpa bagian dalamnya dengan pembesaran yang lebih kecil.
            for (i in 0 until GLASS_STEPS) {
                val f = i.toFloat() / GLASS_STEPS
                val dInset = lensPx * f
                val sInset = lensPx * (1f - f)
                val sl = ((bounds.left + dx + sInset) * k).roundToInt().coerceIn(0, snap.width - 1)
                val st = ((bounds.top + dy + sInset) * k).roundToInt().coerceIn(0, snap.height - 1)
                val sw = ((w - 2 * sInset) * k).roundToInt().coerceIn(1, snap.width - sl)
                val sh = ((h - 2 * sInset) * k).roundToInt().coerceIn(1, snap.height - st)
                clipPath(roundRectPath(w, h, dInset, cornerPx - dInset)) {
                    drawImage(
                        image = snap,
                        srcOffset = IntOffset(sl, st),
                        srcSize = IntSize(sw, sh),
                        dstSize = dstSize,
                        alpha = alpha,
                    )
                }
            }

            // Tint dan tekstur noise halus di atas blur.
            clipPath(path) {
                drawRect(color = tint, alpha = alpha)
                drawNoise(noiseTile, w, h, NOISE_ALPHA * alpha)
            }

            // Kilau tepi bergradasi: terang di kiri atas, redup di tengah, terang lagi di kanan bawah.
            drawPath(
                path = path,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xA6FFFFFF), Color(0x00FFFFFF), Color(0x66FFFFFF)),
                    start = Offset.Zero,
                    end = Offset(w, h),
                ),
                alpha = alpha,
                style = Stroke(width = strokePx * 1.5f),
            )
        }
}

/** Path rounded rect yang di-inset. Dipakai untuk lapis liquid glass dan area blur. */
private fun roundRectPath(w: Float, h: Float, inset: Float, radius: Float): Path {
    return Path().apply {
        addRoundRect(
            RoundRect(
                inset,
                inset,
                w - inset,
                h - inset,
                CornerRadius(maxOf(0f, radius)),
            ),
        )
    }
}

/** Tile noise 128x128. Dibuat sekali, tidak per frame. */
private val noiseTile: ImageBitmap by lazy {
    val size = 128
    val rnd = java.util.Random(7L)
    val pixels = IntArray(size * size) {
        val v = rnd.nextInt(256)
        // Alpha rendah supaya noise terasa seperti butiran, bukan bintik kasar.
        (0x40 shl 24) or (v shl 16) or (v shl 8) or v
    }
    Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/**
 * Menggambar tile noise berulang untuk menutup area w x h.
 * Pengganti ImageShader, yang tidak tersedia di Compose versi ini.
 * Tile di tepi kanan dan bawah dipotong supaya tidak keluar dari area.
 */
private fun DrawScope.drawNoise(tile: ImageBitmap, w: Float, h: Float, alpha: Float) {
    val tileW = tile.width
    val tileH = tile.height
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val cw = minOf(tileW.toFloat(), w - x).roundToInt().coerceAtLeast(1)
            val ch = minOf(tileH.toFloat(), h - y).roundToInt().coerceAtLeast(1)
            drawImage(
                image = tile,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(cw, ch),
                dstOffset = IntOffset(x.roundToInt(), y.roundToInt()),
                dstSize = IntSize(cw, ch),
                alpha = alpha,
            )
            x += tileW
        }
        y += tileH
    }
}

private fun View.screenOffset(): IntOffset {
    val loc = IntArray(2)
    getLocationOnScreen(loc)
    return IntOffset(loc[0], loc[1])
}
