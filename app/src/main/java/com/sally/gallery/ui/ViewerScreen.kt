package com.sally.gallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import com.sally.gallery.data.BlockedTags
import com.sally.gallery.data.DownloadManager
import com.sally.gallery.data.DownloadStatus
import com.sally.gallery.data.MediaType
import com.sally.gallery.data.Post
import com.sally.gallery.data.PostCache
import com.sally.gallery.data.SallyApi
import com.sally.gallery.kit.Glyph
import com.sally.gallery.kit.Kit
import com.sally.gallery.kit.KitButton
import com.sally.gallery.kit.KitChip
import com.sally.gallery.kit.KitGhostButton
import com.sally.gallery.kit.KitIconButton
import com.sally.gallery.kit.KitPlaceholder
import com.sally.gallery.kit.KitSpinner
import com.sally.gallery.kit.KitText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sally.gallery.net.Network

/** Jumlah tag yang dipakai untuk mencari video terkait. Lebih sedikit lebih luas hasilnya. */
private const val RELATED_TAG_COUNT = 2
private const val RELATED_MAX = 20

/**
 * Layar Lihat.
 * - Media membesar dari posisi thumbnail yang diklik (TransitionHub).
 * - Panel media mengikuti aspect ratio file dan menempel di atas (sticky).
 * - Info, tombol download, tag, dan video terkait di bawah panel ikut ter-scroll.
 */
@Composable
fun ViewerScreen(
    postId: Long,
    onBack: () -> Unit,
    onTagClick: (String) -> Unit,
    onPostClick: (Long) -> Unit,
    onOpenDownloads: () -> Unit,
) {
    val api = remember { SallyApi(Network.client) }
    // Posisi thumbnail sumber, dibaca sekali saat layar dibuka.
    val source = remember(postId) { TransitionHub.takeFor(postId) }

    val loaded by produceState<Result<Post>?>(initialValue = null, postId) {
        // Cache dulu, kalau tidak ada baru minta ke API. fetchPost sudah mengembalikan Result.
        value = PostCache.get(postId)?.let { Result.success(it) }
            ?: withContext(Dispatchers.IO) { api.fetchPost(postId) }
    }
    val post = loaded?.getOrNull()

    var related by remember(postId) { mutableStateOf<List<Post>>(emptyList()) }
    LaunchedEffect(post?.id) {
        val current = post ?: return@LaunchedEffect
        if (current.tags.isEmpty()) return@LaunchedEffect
        // Tag pertama dianggap paling mewakili. Hasil dibatasi video, tanpa post ini sendiri.
        val query = current.tags.take(RELATED_TAG_COUNT).joinToString(" ")
        val found = withContext(Dispatchers.IO) { api.search(query, 0).getOrDefault(emptyList()) }
        PostCache.putAll(found)
        related = found
            .filter { it.type == MediaType.VIDEO && it.id != current.id && !BlockedTags.isBlocked(it) }
            .take(RELATED_MAX)
    }

    // Status unduhan post ini, diambil dari daftar global supaya tetap benar saat kembali ke layar ini.
    val downloads by DownloadManager.items.collectAsState()
    val download = downloads.firstOrNull { it.postId == postId }

    // Progres 0..2. 0..1 = thumbnail pindah ke tengah layar, 1..2 = membesar ke ukuran panel.
    // Buka berjalan 0 -> 2, tutup berjalan 2 -> 0 (jalur yang sama dibalik).
    val progress = remember { Animatable(if (source != null) 0f else 2f) }
    var animDone by remember { mutableStateOf(source == null) }
    var panelWindowRect by remember { mutableStateOf<Rect?>(null) }
    var rootWindowRect by remember { mutableStateOf<Rect?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        if (source != null) {
            progress.animateTo(2f, tween(720, easing = LinearEasing))
        }
        animDone = true
    }

    fun closeWithAnimation() {
        if (source == null) {
            onBack()
            return
        }
        scope.launch {
            animDone = false
            progress.animateTo(0f, tween(560, easing = LinearEasing))
            onBack()
        }
    }

    BackHandler { closeWithAnimation() }

    val bg = Kit.colors.background
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { rootWindowRect = it.boundsInWindow() }
            .drawBehind { drawRect(color = bg, alpha = progress.value.coerceIn(0f, 1f)) },
    ) {
        val ratio = post?.aspectRatio ?: if (post?.type == MediaType.VIDEO) 16f / 9f else 4f / 3f
        val panelHeight = (maxWidth / ratio).coerceIn(240.dp, maxHeight * 0.7f)

        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            // Panel media, menempel di atas dan tidak ikut scroll.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(panelHeight)
                    .onGloballyPositioned { panelWindowRect = it.boundsInWindow() }
                    .graphicsLayer {
                        val src = source
                        val dst = panelWindowRect
                        val root = rootWindowRect
                        if (src != null) {
                            if (dst != null && root != null) {
                                // Origin di pojok kiri atas panel, jadi translasi = posisi target - posisi panel.
                                val r = panelRectAt(src, root, dst, progress.value)
                                transformOrigin = TransformOrigin(0f, 0f)
                                scaleX = r.width / dst.width
                                scaleY = r.height / dst.height
                                translationX = r.left - dst.left
                                translationY = r.top - dst.top
                            } else {
                                // Sembunyikan dulu sampai posisi diketahui, supaya tidak ada lompatan.
                                alpha = 0f
                            }
                        }
                    }
                    .background(Color.Black),
            ) {
                if (post != null) {
                    if (post.thumbUrl != null) {
                        AsyncImage(
                            model = post.thumbUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        KitPlaceholder(Modifier.fillMaxSize())
                    }

                    if (animDone) {
                        if (post.type == MediaType.VIDEO) {
                            GalleryVideoPlayer(url = post.mediaUrl, modifier = Modifier.fillMaxSize())
                        } else {
                            AsyncImage(
                                model = post.mediaUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
                if (post == null && loaded == null) {
                    KitSpinner(Modifier.align(Alignment.Center).size(36.dp))
                }

                KitIconButton(
                    glyph = Glyph.BACK,
                    onClick = { closeWithAnimation() },
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                )
            }

            // Bagian info yang bisa di-scroll di bawah panel.
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                val failure = loaded?.exceptionOrNull()
                if (failure != null) {
                    KitText(failure.message ?: "Failed to load", Kit.type.body, Kit.colors.danger)
                    Spacer(Modifier.height(10.dp))
                    KitGhostButton("Back", { closeWithAnimation() })
                }

                if (post != null) {
                    KitText("Post #${post.id}", Kit.type.title, Kit.colors.text)
                    Spacer(Modifier.height(6.dp))
                    val details = buildList {
                        add("Score ${post.score}")
                        post.durationSec?.let { add("Duration %.1f s".format(it)) }
                        post.width?.let { w -> post.height?.let { h -> add("${w}×${h}") } }
                    }.joinToString("  •  ")
                    KitText(details, Kit.type.caption, Kit.colors.textMuted)

                    Spacer(Modifier.height(14.dp))
                    KitButton(
                        text = when (download?.status) {
                            null, DownloadStatus.CANCELLED, DownloadStatus.DONE -> "Download"
                            DownloadStatus.QUEUED -> "Queued"
                            DownloadStatus.RUNNING -> "Downloading..."
                            DownloadStatus.PAUSED -> "Resume download"
                            DownloadStatus.FAILED -> "Retry download"
                        },
                        onClick = {
                            when (download?.status) {
                                null, DownloadStatus.CANCELLED, DownloadStatus.DONE -> DownloadManager.enqueue(post)
                                DownloadStatus.PAUSED, DownloadStatus.FAILED -> DownloadManager.resume(post.id)
                                else -> onOpenDownloads()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    KitGhostButton("All downloads", onOpenDownloads, Modifier.fillMaxWidth())

                    val d = download
                    if (d != null) {
                        when (d.status) {
                            DownloadStatus.DONE -> {
                                Spacer(Modifier.height(6.dp))
                                KitText("Saved to ${d.location}", Kit.type.caption, Kit.colors.accent)
                            }
                            DownloadStatus.FAILED -> {
                                Spacer(Modifier.height(6.dp))
                                KitText(d.error ?: "Download failed", Kit.type.caption, Kit.colors.danger)
                            }
                            else -> Unit
                        }
                    }

                    if (post.tags.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        KitText("Tags", Kit.type.label, Kit.colors.accent)
                        Spacer(Modifier.height(6.dp))
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            post.tags.forEach { tag ->
                                KitChip(tag) { onTagClick(tag) }
                            }
                        }
                    }

                    if (related.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        KitText("Related videos", Kit.type.label, Kit.colors.accent)
                        Spacer(Modifier.height(6.dp))
                        // Grid dua kolom yang ikut scroll bersama halaman. Dibuat dari baris biasa,
                        // karena grid lazy tidak bisa ditaruh di dalam kolom yang sudah bisa di-scroll.
                        related.chunked(2).forEach { pair ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                pair.forEach { item ->
                                    RelatedTile(
                                        post = item,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onPostClick(item.id) },
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Kotak panel pada progres p (0..2).
 * 0..1: thumbnail berpindah ke tengah layar dengan ukuran tetap.
 * 1..2: dari tengah layar, kotak membesar ke ukuran panel penuh.
 */
private fun panelRectAt(src: Rect, root: Rect, dst: Rect, p: Float): Rect {
    val centered = Rect(
        left = root.center.x - src.width / 2f,
        top = root.center.y - src.height / 2f,
        right = root.center.x + src.width / 2f,
        bottom = root.center.y + src.height / 2f,
    )
    return if (p <= 1f) {
        lerpRect(src, centered, FastOutSlowInEasing.transform(p.coerceIn(0f, 1f)))
    } else {
        lerpRect(centered, dst, FastOutSlowInEasing.transform((p - 1f).coerceIn(0f, 1f)))
    }
}

private fun lerpRect(a: Rect, b: Rect, t: Float): Rect = Rect(
    left = lerp(a.left, b.left, t),
    top = lerp(a.top, b.top, t),
    right = lerp(a.right, b.right, t),
    bottom = lerp(a.bottom, b.bottom, t),
)

/** Kartu video terkait. Ketuk untuk membuka video tersebut di Lihat. */
@Composable
private fun RelatedTile(post: Post, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .aspectRatio(16f / 10f)
            .clip(RoundedCornerShape(10.dp))
            .background(Kit.colors.surface)
            .clickable(onClick = onClick),
    ) {
        if (post.thumbUrl != null) {
            AsyncImage(
                model = post.thumbUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            KitPlaceholder(Modifier.fillMaxSize())
        }
        KitText(
            "VIDEO",
            Kit.type.caption,
            Kit.colors.text,
            Modifier
                .align(Alignment.BottomStart)
                .padding(6.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xB3000000))
                .padding(horizontal = 6.dp, vertical = 3.dp),
        )
    }
}
