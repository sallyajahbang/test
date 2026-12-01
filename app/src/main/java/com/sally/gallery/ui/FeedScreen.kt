package com.sally.gallery.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sally.gallery.data.BlockedTags
import com.sally.gallery.data.MediaFilter
import com.sally.gallery.data.Post
import com.sally.gallery.data.PostCache
import com.sally.gallery.data.SallyApi
import com.sally.gallery.data.SortMode
import com.sally.gallery.data.TimeRange
import com.sally.gallery.data.applyLocal
import com.sally.gallery.kit.Glyph
import com.sally.gallery.kit.Kit
import com.sally.gallery.kit.KitChip
import com.sally.gallery.kit.KitGhostButton
import com.sally.gallery.kit.KitIconButton
import com.sally.gallery.kit.KitSearchField
import com.sally.gallery.kit.KitSpinner
import com.sally.gallery.kit.KitText
import com.sally.gallery.nativecore.NativeTagTrie
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.sally.gallery.net.Network

data class FeedUiState(
    val query: String = "",
    val suggestions: List<String> = emptyList(),
    val sort: SortMode = SortMode.NEWEST,
    val time: TimeRange = TimeRange.ANY,
    val media: MediaFilter = MediaFilter.ALL,
    val searchedTerms: List<String> = emptyList(),
    val raw: List<Post> = emptyList(),
    val visible: List<Post> = emptyList(),
    val page: Int = 0,
    val loading: Boolean = false,
    val hasMore: Boolean = true,
    val error: String? = null,
)

/**
 * State Home. ViewModel hidup selama entri back stack Home masih ada,
 * jadi kembali dari Lihat tidak membuat ulang data maupun posisi scroll.
 */
class FeedViewModel : ViewModel() {
    private val api = SallyApi(Network.client)
    private val trie: NativeTagTrie? = runCatching { NativeTagTrie() }.getOrNull()

    /** Posisi scroll grid disimpan di sini, bukan di composable. */
    val gridState = LazyGridState()

    var state by mutableStateOf(FeedUiState())
        private set

    private var started = false
    private var suggestJob: Job? = null

    /** Dipanggil dari UI, tapi hanya berjalan sekali per ViewModel. */
    fun start(initialQuery: String) {
        if (started) return
        started = true
        state = state.copy(query = initialQuery)
        submit()
    }

    fun onQueryChange(text: String) {
        state = state.copy(query = text)
        scheduleSuggest()
    }

    fun clearQuery() {
        state = state.copy(query = "", suggestions = emptyList())
    }

    fun pickSuggestion(tag: String) {
        val words = state.query.trim().split(' ').filter { it.isNotBlank() }.dropLast(1)
        val next = (words + tag).joinToString(" ") + " "
        state = state.copy(query = next, suggestions = emptyList())
    }

    fun submit() {
        val tokens = state.query.trim().split(' ').filter { it.isNotBlank() }
        tokens.forEach { trie?.insert(it, 5) }
        state = state.copy(
            searchedTerms = tokens,
            raw = emptyList(),
            visible = emptyList(),
            page = 0,
            hasMore = true,
            suggestions = emptyList(),
        )
        load(0)
    }

    fun applyFilters(sort: SortMode, time: TimeRange, media: MediaFilter) {
        val serverChanged = sort != state.sort
        state = state.copy(sort = sort, time = time, media = media)
        if (serverChanged) submit() else recomputeVisible()
    }

    /** Dipanggil grid saat layar mendekati akhir daftar (infinite scroll). */
    fun loadMore() {
        if (state.loading || !state.hasMore) return
        load(state.page + 1)
    }

    fun retry() {
        if (state.raw.isEmpty()) submit() else loadMore()
    }

    fun addBlocked(tag: String) {
        if (BlockedTags.add(tag)) recomputeVisible()
    }

    fun removeBlocked(tag: String) {
        BlockedTags.remove(tag)
        recomputeVisible()
    }

    private fun load(page: Int) {
        val snapshot = state
        state = state.copy(loading = true, error = null)
        viewModelScope.launch {
            // API memakai satu string tag yang dipisah spasi, meta-tag sort ikut di dalamnya.
            val tags = (snapshot.searchedTerms + listOfNotNull(snapshot.sort.serverTag)).joinToString(" ")
            val result = api.search(tags, page)
            result.fold(
                onSuccess = { batch ->
                    PostCache.putAll(batch)
                    batch.forEach { post -> post.tags.forEach { trie?.insert(it, 1) } }
                    val merged = if (page == 0) batch else state.raw + batch
                    state = state.copy(
                        raw = merged,
                        page = page,
                        hasMore = batch.size >= SallyApi.PAGE_SIZE,
                        loading = false,
                    )
                    recomputeVisible()
                },
                onFailure = { e ->
                    state = state.copy(loading = false, error = e.message ?: "Failed to load")
                },
            )
        }
    }

    private fun recomputeVisible() {
        val now = System.currentTimeMillis() / 1000
        // Tag yang disembunyikan disaring di sini, jadi perubahan daftar langsung terlihat.
        val visible = state.raw
            .filterNot { BlockedTags.isBlocked(it) }
            .applyLocal(state.sort, state.time, state.media, now)
        state = state.copy(visible = visible)
    }

    private fun scheduleSuggest() {
        suggestJob?.cancel()
        val token = state.query.substringAfterLast(' ').trim()
        if (token.isEmpty()) {
            state = state.copy(suggestions = emptyList())
            return
        }
        suggestJob = viewModelScope.launch {
            delay(250)
            val remote: List<String> = api.autocomplete(token).getOrDefault(emptyList())
            val local: List<String> = trie?.suggest(token, 8) ?: emptyList()
            state = state.copy(suggestions = (remote + local).distinct().take(10))
        }
    }

    override fun onCleared() {
        trie?.close()
    }
}

@Composable
fun FeedScreen(
    initialQuery: String,
    onPost: (Post, Rect) -> Unit,
    onOpenDownloads: () -> Unit,
    vm: FeedViewModel = viewModel(),
) {
    val s = vm.state
    var showFilter by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.start(initialQuery) }

    val density = LocalDensity.current
    var headerPx by remember { mutableIntStateOf(0) }
    val headerHeight = with(density) { headerPx.toDp() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Kit.colors.background)
            .statusBarsPadding(),
    ) {
        val error = s.error
        if (error != null && s.raw.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(top = headerHeight + 8.dp)) {
                ErrorState(message = error, onRetry = vm::retry)
            }
        } else {
            PostGrid(
                posts = s.visible,
                state = vm.gridState,
                onClick = onPost,
                topPadding = headerHeight + 8.dp,
                onNearEnd = vm::loadMore,
                footer = {
                    when {
                        s.loading -> KitSpinner(Modifier.padding(16.dp).size(28.dp))
                        s.error != null && s.raw.isNotEmpty() ->
                            KitGhostButton("Try again", vm::retry, Modifier.padding(12.dp))
                        s.raw.isEmpty() -> KitText("No results", Kit.type.body, Kit.colors.textMuted, Modifier.padding(16.dp))
                        !s.hasMore -> KitText("End of results", Kit.type.caption, Kit.colors.textMuted, Modifier.padding(16.dp))
                    }
                },
            )
        }

        // Header sticky di atas dan mengambang: search bar, tombol filter, popup saran, dan judul.
        // Bagian di antaranya transparan, jadi hasil grid tetap terlihat di belakangnya.
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { headerPx = it.height }
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KitSearchField(
                    value = s.query,
                    onValueChange = vm::onQueryChange,
                    onSubmit = vm::submit,
                    onClear = vm::clearQuery,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                KitIconButton(Glyph.DOWNLOAD, onClick = onOpenDownloads)
                Spacer(Modifier.width(8.dp))
                KitIconButton(Glyph.FILTER, onClick = { showFilter = true })
            }

            if (s.suggestions.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                // Popup saran tag mengambang di bawah search bar.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Kit.colors.surface)
                        .padding(6.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    s.suggestions.forEach { tag ->
                        KitChip(tag) { vm.pickSuggestion(tag) }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            val title = if (s.searchedTerms.isEmpty()) "Newest" else "Results: ${s.searchedTerms.joinToString(", ")}"
            Column(
                Modifier
                    .clip(RoundedCornerShape(Kit.radius))
                    .background(Kit.colors.surface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                KitText(title, Kit.type.title, Kit.colors.text)
                KitText(
                    "${s.sort.label} • ${s.time.label} • ${s.media.label}",
                    Kit.type.caption,
                    Kit.colors.textMuted,
                )
            }
        }
    }

    if (showFilter) {
        FilterDialog(
            current = FilterState(s.sort, s.time, s.media),
            blocked = BlockedTags.tags,
            onAddBlocked = vm::addBlocked,
            onRemoveBlocked = vm::removeBlocked,
            onApply = { f ->
                showFilter = false
                vm.applyFilters(f.sort, f.time, f.media)
            },
            onDismiss = { showFilter = false },
        )
    }
}
