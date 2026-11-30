package com.sally.editor

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.SurfaceView
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** Backdrop blur untuk sheet dan dialog: snapshot layar yang di-blur library C++. */
class BlurBackdrop(private val window: Window?) {
    var image by mutableStateOf<ImageBitmap?>(null)
        private set

    /** Ambil blur layar saat ini (sebelum overlay muncul), lalu jalankan [show]. */
    fun present(show: () -> Unit) {
        val w = window
        if (w == null) {
            show()
            return
        }
        BlurCapture.captureWindow(w) { blurred ->
            if (blurred != null) image = blurred.asImageBitmap()
            show()
        }
    }
}

val LocalBlurBackdrop = staticCompositionLocalOf<BlurBackdrop> {
    error("LocalBlurBackdrop belum disediakan")
}

@Composable
fun rememberBlurBackdrop(): BlurBackdrop {
    val activity = LocalContext.current.findActivity()
    return remember(activity) { BlurBackdrop(activity?.window) }
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/** Dialog layar penuh dengan backdrop blur di belakang kartu. */
@Composable
fun BlurDialog(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    val backdrop = LocalBlurBackdrop.current
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, dimAmount = 0f)
    ) {
        val view = LocalView.current
        DisposableEffect(view) {
            (view.parent as? DialogWindowProvider)?.window?.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
            onDispose { }
        }
        Box(Modifier.fillMaxSize()) {
            backdrop.image?.let { img ->
                Image(
                    bitmap = img,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(Modifier.fillMaxSize().background(Palette.Bg.copy(alpha = 0.45f)))
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                content()
            }
        }
    }
}

/** Ambient blur realtime: frame preview di-blur (C++) lalu jadi latar di belakang video. */
@Composable
fun AmbientBlur(view: SurfaceView, modifier: Modifier = Modifier) {
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(view) {
        while (isActive) {
            val src = BlurCapture.captureSurface(view)
            if (src != null) {
                val blurred = withContext(Dispatchers.Default) { BlurCapture.blurredCopy(src, 8, 3) }
                if (blurred != null) frame = blurred.asImageBitmap()
            }
            delay(150L)
        }
    }
    frame?.let { img ->
        Image(
            bitmap = img,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    }
}
