package com.sally.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.sally.launcher.AppItem
import com.sally.launcher.AppRepository
import com.sally.launcher.SpringValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun LauncherRoot(
    apps: List<AppItem>,
    wallpaper: ImageBitmap?,
    homeTick: Int
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // 0f = beranda, 1f = app drawer terbuka
    val drawer = remember { SpringValue(0f) }
    val intro = remember { SpringValue(1f) }
    val jobRef = remember { mutableStateOf<Job?>(null) }
    var heightPx by remember { mutableFloatStateOf(1f) }

    fun settle(target: Float, velocity: Float? = null) {
        jobRef.value?.cancel()
        jobRef.value = scope.launch { drawer.animateTo(target, velocity) }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    intro.snapTo(0.92f)
                    intro.animateTo(1f)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(homeTick) {
        if (homeTick > 0 && drawer.value > 0f) settle(0f)
    }

    BackHandler(enabled = drawer.value > 0f) { settle(0f) }

    val onLaunch: (AppItem, Rect) -> Unit = { app, bounds ->
        AppRepository.launchWithZoom(context, view, app, bounds)
    }

    Box(
        Modifier
            .fillMaxSize()
            // Cadangan jika wallpaper sistem tidak bisa dibaca
            .background(
                Brush.verticalGradient(listOf(Color(0xFF1E3C72), Color(0xFF2A5298)))
            )
            .onSizeChanged { heightPx = it.height.toFloat() }
            .draggable(
                state = rememberDraggableState { dy ->
                    drawer.snapTo((drawer.value - dy / heightPx).coerceIn(0f, 1f))
                },
                orientation = Orientation.Vertical,
                onDragStarted = { jobRef.value?.cancel() },
                onDragStopped = { velocity ->
                    val fracVel = -velocity / heightPx
                    val target = when {
                        fracVel > 0.6f -> 1f
                        fracVel < -0.6f -> 0f
                        drawer.value > 0.5f -> 1f
                        else -> 0f
                    }
                    settle(target, fracVel)
                }
            )
    ) {
        // Wallpaper sistem, tetap di belakang dan tidak ikut animasi beranda
        if (wallpaper != null) {
            Image(
                bitmap = wallpaper,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = drawer.value
                    val s = (1f - 0.08f * p) * intro.value
                    scaleX = s
                    scaleY = s
                    alpha = ((1f - p * 0.7f) * intro.value).coerceIn(0f, 1f)
                }
        ) {
            HomeScreen(apps = apps, onLaunch = onLaunch)
        }

        if (drawer.value > 0f) {
            AppDrawer(
                apps = apps,
                onLaunch = onLaunch,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = (1f - drawer.value) * heightPx
                        alpha = drawer.value.coerceIn(0f, 1f)
                    }
            )
        }
    }
}
