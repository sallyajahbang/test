package com.sally.gallery.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.sally.gallery.data.MediaFilter
import com.sally.gallery.data.MediaType
import com.sally.gallery.data.Post
import com.sally.gallery.data.SortMode
import com.sally.gallery.data.TimeRange
import com.sally.gallery.kit.Glyph
import com.sally.gallery.kit.Kit
import com.sally.gallery.kit.KitChip
import com.sally.gallery.kit.KitDialog
import com.sally.gallery.kit.KitGhostButton
import com.sally.gallery.kit.KitGlyph
import com.sally.gallery.kit.KitPlaceholder
import com.sally.gallery.kit.KitRadioRow
import com.sally.gallery.kit.KitSearchField
import com.sally.gallery.kit.KitText

data class FilterState(
    val sort: SortMode,
    val time: TimeRange,
    val media: MediaFilter,
)

/** Jarak (dalam item) dari akhir daftar saat halaman berikutnya mulai dimuat. */
private const val PREFETCH_DISTANCE = 12

/**
 * Grid Home dengan infinite scroll. Saat item yang tampil sudah dekat akhir daftar,
 * [onNearEnd] dipanggil untuk memuat halaman berikutnya.
 * Tile diberi tinggi minimal 160dp supaya placeholder tetap terlihat saat memuat.
 */
@Composable
fun PostGrid(
    posts: List<Post>,
    state: LazyGridState,
    onClick: (Post, Rect) -> Unit,
    topPadding: Dp,
    onNearEnd: () -> Unit,
    footer: @Composable () -> Unit,
) {
    val nearEnd by remember(posts.size) {
        derivedStateOf {
            // Indeks footer sama dengan jumlah post, jadi item terakhir yang tampil bisa melewati daftar.
            val lastVisible = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            posts.isNotEmpty() && lastVisible >= posts.size - PREFETCH_DISTANCE
        }
    }
    // Dijalankan ulang saat jumlah post berubah, supaya halaman berikutnya tetap dimuat
    // kalau pemuatan sebelumnya selesai dan layar masih dekat akhir daftar.
    LaunchedEffect(nearEnd, posts.size) {
        if (nearEnd) onNearEnd()
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        state = state,
        modifier = Modifier.fillMaxSize(),
        // Ruang di atas agar item pertama tidak tertutup header yang mengambang.
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = topPadding, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(posts, key = { it.id }) { post ->
            PostTile(post, onClick)
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { footer() }
        }
    }
}

@Composable
private fun PostTile(post: Post, onClick: (Post, Rect) -> Unit) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val ratio = (post.aspectRatio ?: 1f).coerceIn(0.5f, 2.5f)

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick(post, bounds) },
    ) {
        val tileHeight = maxOf(160.dp, maxWidth / ratio)
        Box(
            Modifier
                .fillMaxWidth()
                .height(tileHeight)
                .background(Kit.colors.surface),
        ) {
            KitPlaceholder(Modifier.fillMaxSize())
            if (post.thumbUrl != null) {
                AsyncImage(
                    model = post.thumbUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (post.type == MediaType.VIDEO) {
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xB3000000))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KitGlyph(Glyph.VIDEO, Kit.colors.text, Modifier.size(12.dp))
                    Spacer(Modifier.size(4.dp))
                    KitText("VIDEO", Kit.type.caption, Kit.colors.text)
                }
            }
        }
    }
}

@Composable
fun FilterDialog(
    current: FilterState,
    blocked: Set<String>,
    onAddBlocked: (String) -> Unit,
    onRemoveBlocked: (String) -> Unit,
    onApply: (FilterState) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember { mutableStateOf(current) }
    var blockInput by remember { mutableStateOf("") }

    KitDialog(
        title = "Filter",
        confirmText = "Apply",
        onConfirm = { onApply(draft) },
        onDismiss = onDismiss,
    ) {
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
            GroupTitle("Sort")
            SortMode.entries.forEach { mode ->
                KitRadioRow(mode.label, draft.sort == mode) { draft = draft.copy(sort = mode) }
            }
            Spacer(Modifier.height(10.dp))
            GroupTitle("Time")
            TimeRange.entries.forEach { range ->
                KitRadioRow(range.label, draft.time == range) { draft = draft.copy(time = range) }
            }
            Spacer(Modifier.height(10.dp))
            GroupTitle("Type")
            MediaFilter.entries.forEach { media ->
                KitRadioRow(media.label, draft.media == media) { draft = draft.copy(media = media) }
            }
            Spacer(Modifier.height(10.dp))
            GroupTitle("Hidden tags")
            KitSearchField(
                value = blockInput,
                onValueChange = { blockInput = it },
                onSubmit = {
                    onAddBlocked(blockInput)
                    blockInput = ""
                },
                onClear = { blockInput = "" },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "Tag to hide, e.g. some_tag",
            )
            Spacer(Modifier.height(8.dp))
            if (blocked.isEmpty()) {
                KitText("No hidden tags", Kit.type.caption, Kit.colors.textMuted)
            } else {
                KitText("Tap a tag to show it again", Kit.type.caption, Kit.colors.textMuted)
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    blocked.sorted().forEach { tag ->
                        KitChip(tag) { onRemoveBlocked(tag) }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupTitle(text: String) {
    KitText(text, Kit.type.label, Kit.colors.accent, Modifier.padding(vertical = 4.dp))
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        KitText(message, Kit.type.body, Kit.colors.danger)
        Spacer(Modifier.height(12.dp))
        KitGhostButton("Try again", onRetry)
    }
}
