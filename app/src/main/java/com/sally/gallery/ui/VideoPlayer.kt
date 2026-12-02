package com.sally.gallery.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.sally.gallery.kit.Glyph
import com.sally.gallery.kit.Kit
import com.sally.gallery.kit.KitIconButton
import com.sally.gallery.kit.KitSpinner
import com.sally.gallery.kit.KitText
import com.sally.gallery.net.Network
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Pemutar video dengan kontrol buatan sendiri (Compose).
 * ExoPlayer hanya dipakai sebagai mesin pemutar, tanpa controller bawaan.
 * Tombol fullscreen membuka pemutar yang sama di layar penuh, memakai satu instance ExoPlayer.
 */
@Composable
fun GalleryVideoPlayer(url: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember(url) {
        // Default ExoPlayer memakai HttpURLConnection dan DNS sistem. Itu bisa lambat atau terblokir,
        // sementara download (lewat OkHttp + DoH) tetap jalan. Jadi pemutar juga lewat OkHttp.
        // DefaultDataSource tetap dipakai untuk content:// dan file:// (media hasil download).
        val httpFactory = OkHttpDataSource.Factory(Network.media)
        val mediaFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, httpFactory))
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaFactory)
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(url))
                repeatMode = Player.REPEAT_MODE_OFF
                prepare()
                playWhenReady = true
            }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }

    // Pause otomatis saat aplikasi masuk background.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var muted by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var fullscreen by remember { mutableStateOf(false) }

    // Polling status player untuk progres, durasi, dan status putar.
    LaunchedEffect(player) {
        while (isActive) {
            playing = player.isPlaying
            buffering = player.playbackState == Player.STATE_BUFFERING ||
                player.playbackState == Player.STATE_IDLE
            position = player.currentPosition
            duration = player.duration.takeIf { it > 0 } ?: 0L
            delay(200)
        }
    }

    // Kontrol menghilang sendiri 2,5 detik setelah video berputar.
    LaunchedEffect(controlsVisible, playing) {
        if (controlsVisible && playing) {
            delay(2500)
            controlsVisible = false
        }
    }

    val onPlayPause: () -> Unit = { if (playing) player.pause() else player.play() }
    val onSeek: (Float) -> Unit = { fraction ->
        val target = (fraction * duration).toLong()
        player.seekTo(target)
        position = target
    }
    val onToggleMute: () -> Unit = {
        muted = !muted
        player.volume = if (muted) 0f else 1f
    }

    Box(
        modifier
            .background(Color.Black)
            .clickable { controlsVisible = !controlsVisible },
    ) {
        // Saat fullscreen, pemutar inline dilepas dari layar supaya frame video hanya tampil di dialog.
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).also {
                    it.useController = false
                    it.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            update = { view -> view.player = if (fullscreen) null else player },
            modifier = Modifier.fillMaxSize(),
        )

        if (buffering) {
            KitSpinner(Modifier.align(Alignment.Center).size(40.dp))
        }

        VideoControls(
            visible = controlsVisible,
            playing = playing,
            position = position,
            duration = duration,
            muted = muted,
            isFullscreen = false,
            onPlayPause = onPlayPause,
            onSeek = onSeek,
            onToggleMute = onToggleMute,
            onToggleFullscreen = { fullscreen = true },
        )
    }

    if (fullscreen) {
        Dialog(
            onDismissRequest = { fullscreen = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            HideSystemBars()
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable { controlsVisible = !controlsVisible },
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).also {
                            it.player = player
                            it.useController = false
                            it.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )

                if (buffering) {
                    KitSpinner(Modifier.align(Alignment.Center).size(40.dp))
                }

                VideoControls(
                    visible = controlsVisible,
                    playing = playing,
                    position = position,
                    duration = duration,
                    muted = muted,
                    isFullscreen = true,
                    onPlayPause = onPlayPause,
                    onSeek = onSeek,
                    onToggleMute = onToggleMute,
                    onToggleFullscreen = { fullscreen = false },
                )
            }
        }
    }
}

/** Bar kontrol bawah: play/pause, waktu, mute, dan fullscreen. Dipakai di inline dan fullscreen. */
@Composable
private fun BoxScope.VideoControls(
    visible: Boolean,
    playing: Boolean,
    position: Long,
    duration: Long,
    muted: Boolean,
    isFullscreen: Boolean,
    onPlayPause: () -> Unit,
    onSeek: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Color(0x99000000))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SeekBar(
                progress = if (duration > 0) position.toFloat() / duration.toFloat() else 0f,
                onSeek = onSeek,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                KitIconButton(
                    glyph = if (playing) Glyph.PAUSE else Glyph.PLAY,
                    onClick = onPlayPause,
                )
                Spacer(Modifier.width(8.dp))
                KitText(
                    "${formatTime(position)} / ${formatTime(duration)}",
                    Kit.type.caption,
                    Kit.colors.text,
                )
                Spacer(Modifier.weight(1f))
                KitIconButton(
                    glyph = if (muted) Glyph.VOLUME_OFF else Glyph.VOLUME_ON,
                    onClick = onToggleMute,
                )
                Spacer(Modifier.width(8.dp))
                KitIconButton(
                    glyph = if (isFullscreen) Glyph.FULLSCREEN_EXIT else Glyph.FULLSCREEN,
                    onClick = onToggleFullscreen,
                )
            }
        }
    }
}

/** Menyembunyikan status bar dan navigation bar selama dialog fullscreen terbuka. */
@Composable
private fun HideSystemBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BY_SWIPE
        }
        onDispose {
            if (window != null) {
                WindowInsetsControllerCompat(window, window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}

@Composable
private fun SeekBar(progress: Float, onSeek: (Float) -> Unit) {
    var width by remember { mutableStateOf(1f) }
    val fraction = progress.coerceIn(0f, 1f)

    Box(
        Modifier
            .fillMaxWidth()
            .height(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x66000000))
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures { offset -> onSeek((offset.x / width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    onSeek((change.position.x / width).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(Color(0x40FFFFFF)),
        )
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .height(4.dp)
                .clip(CircleShape)
                .background(Kit.colors.accent),
        )
    }
}

private fun formatTime(ms: Long): String {
    val total = ms.coerceAtLeast(0L) / 1000
    return "%d:%02d".format(total / 60, total % 60)
}
