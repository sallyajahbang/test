package com.sally.gallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import com.sally.gallery.data.BlockedTags
import com.sally.gallery.data.DownloadState
import com.sally.gallery.data.Downloader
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
) {
    val api = remember { SallyApi(Network.client) }
    // Posisi thumbnail sumber, dibaca sekali saat layar dibuka.
    val source = remember(postId) { TransitionHub.takeFor(postId) }
    val context = LocalContext.current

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

    val progress = remember { Animatable(if (source != null) 0f else 1f) }
    var animDone by remember { mutableStateOf(source == null) }
    var panelWindowRect by remember { mutableStateOf<Rect?>(null) }
    val scope = rememberCoroutineScope()

    var download by remember(postId) { mutableStateOf<DownloadState>(DownloadState.Idle) }

    fun startDownload(target: Post) {
        if (download == DownloadState.Working) return
        download = DownloadState.Working
        scope.launch {
            download = withContext(Dispatchers.IO) { Downloader.save(context, target) }.fold(
                onSuccess = { DownloadState.Saved(it) },
                onFailure = { DownloadState.Failed(it.message ?: "Download failed") },
            )
        }
    }

    LaunchedEffect(Unit) {
        if (source != null) {
            progress.animateTo(1f, tween(360, easing = FastOutSlowInEasing))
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
            progress.animateTo(0f, tween(260, easing = FastOutSlowInEasing))
            onBack()
        }
    }

    BackHandler { closeWithAnimation() }

    val bg = Kit.colors.background
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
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
                        if (src != null && dst != null) {
                            val p = progress.value
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = lerp(src.width / dst.width, 1f, p)
                            scaleY = lerp(src.height / dst.height, 1f, p)
                            translationX = (src.left - dst.left) * (1f - p)
                            translationY = (src.top - dst.top) * (1f - p)
                        }
                        // Sembunyikan dulu sampai posisi awal diketahui, supaya tidak ada lompatan.
                        alpha = if (src != null && dst == null) 0f else 1f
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
                        text = if (download == DownloadState.Working) "Downloading..." else "Download",
                        onClick = { startDownload(post) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    when (val state = download) {
                        is DownloadState.Saved -> {
                            Spacer(Modifier.height(6.dp))
                            KitText("Saved to ${state.location}", Kit.type.caption, Kit.colors.accent)
                        }
                        is DownloadState.Failed -> {
                            Spacer(Modifier.height(6.dp))
                            KitText(state.message, Kit.type.caption, Kit.colors.danger)
                        }
                        else -> Unit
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
                        LazyRow(
                            Modifier.fillMaxWidth().height(100.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(related, key = { it.id }) { item ->
                                RelatedTile(item) { onPostClick(item.id) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Kartu video terkait. Ketuk untuk membuka video tersebut di Lihat. */
@Composable
private fun RelatedTile(post: Post, onClick: () -> Unit) {
    Box(
        Modifier
            .width(160.dp)
            .fillMaxSize()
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
