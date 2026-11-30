package com.sally.gallery.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sally.gallery.data.MediaFilter
import com.sally.gallery.data.Post
import com.sally.gallery.data.PostCache
import com.sally.gallery.data.SallyApi
import com.sally.gallery.data.SortMode
import com.sally.gallery.data.TimeRange
import com.sally.gallery.data.applyLocal
import com.sally.gallery.nativecore.NativeTagTrie
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FeedUiState(
    val query: String = "",
    val suggestions: List<String> = emptyList(),
    val searchedTerms: String = "",
    val sort: SortMode = SortMode.NEWEST,
    val time: TimeRange = TimeRange.ANY,
    val media: MediaFilter = MediaFilter.ALL,
    val rawPosts: List<Post> = emptyList(),
    val page: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)

/** Beranda sekaligus pencarian. Query kosong berarti menampilkan post terbaru. */
class FeedViewModel : ViewModel() {
    private val api = SallyApi()

    // Null jika library native gagal dimuat; autocomplete tetap jalan dari API.
    private val trie: NativeTagTrie? = runCatching { NativeTagTrie() }.getOrNull()

    private val _state = MutableStateFlow(FeedUiState())
    val state: StateFlow<FeedUiState> = _state.asStateFlow()

    private var suggestJob: Job? = null

    fun start(initialQuery: String) {
        _state.update { it.copy(query = initialQuery) }
        submit()
    }

    fun onQueryChange(text: String) {
        _state.update { it.copy(query = text) }
        scheduleSuggest(text)
    }

    fun clearQuery() {
        _state.update { it.copy(query = "") }
        submit()
    }

    fun pickSuggestion(tag: String) {
        val head = _state.value.query.substringBeforeLast(' ', "")
        _state.update { it.copy(query = if (head.isEmpty()) "$tag " else "$head $tag ") }
        submit()
    }

    fun submit() {
        suggestJob?.cancel()
        val terms = _state.value.query.trim()
        terms.split(' ').filter { it.isNotBlank() }.forEach { trie?.insert(it, 5) }

        _state.update {
            it.copy(
                suggestions = emptyList(),
                searchedTerms = terms,
                rawPosts = emptyList(),
                page = 0,
                hasMore = false,
            )
        }
        load(page = 0)
    }

    /** Dipanggil dari dialog filter. Pergantian urutan memuat ulang dari server, filter lain hanya di sisi aplikasi. */
    fun applyFilters(sort: SortMode, time: TimeRange, media: MediaFilter) {
        val sortChanged = sort != _state.value.sort
        _state.update { it.copy(sort = sort, time = time, media = media) }
        if (sortChanged) submit()
    }

    fun loadMore() {
        val s = _state.value
        if (s.hasMore && !s.loading) load(page = s.page + 1)
    }

    private fun load(page: Int) {
        val s = _state.value
        val tags = listOfNotNull(s.searchedTerms.takeIf { it.isNotBlank() }, s.sort.serverTag)
            .joinToString(" ")

        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            api.search(tags, page)
                .onSuccess { batch ->
                    PostCache.putAll(batch)
                    batch.forEach { post -> post.tags.forEach { trie?.insert(it, 1) } }
                    _state.update { st ->
                        st.copy(
                            loading = false,
                            page = page,
                            rawPosts = if (page == 0) batch else st.rawPosts + batch,
                            hasMore = batch.size >= SallyApi.PAGE_SIZE,
                        )
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(loading = false, error = e.message ?: "Gagal memuat") }
                }
        }
    }

    /** Autocomplete untuk kata terakhir. Debounce 250 ms, lalu gabung hasil API dengan trie lokal. */
    private fun scheduleSuggest(text: String) {
        suggestJob?.cancel()
        val token = text.substringAfterLast(' ').trim()
        if (token.isEmpty()) {
            _state.update { it.copy(suggestions = emptyList()) }
            return
        }
        suggestJob = viewModelScope.launch {
            delay(250)
            val remote = api.autocomplete(token).getOrNull().orEmpty()
            val local: List<String> = trie?.suggest(token, 8) ?: emptyList()
            _state.update { it.copy(suggestions = (remote + local).distinct().take(10)) }
        }
    }

    override fun onCleared() {
        suggestJob?.cancel()
        trie?.close()
        super.onCleared()
    }
}

@Composable
fun FeedScreen(
    initialQuery: String,
    onPost: (Long) -> Unit,
    vm: FeedViewModel = viewModel(),
) {
    val state by vm.state.collectAsState()
    var showFilter by remember { mutableStateOf(false) }
    LaunchedEffect(initialQuery) { vm.start(initialQuery) }

    val visible = state.rawPosts.applyLocal(state.sort, state.time, state.media)

    if (showFilter) {
        FilterDialog(
            current = FilterState(state.sort, state.time, state.media),
            onApply = { f ->
                vm.applyFilters(f.sort, f.time, f.media)
                showFilter = false
            },
            onDismiss = { showFilter = false },
        )
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = vm::onQueryChange,
                singleLine = true,
                placeholder = { Text("Cari tag, contoh: landscape") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = vm::clearQuery) {
                            Icon(Icons.Filled.Close, contentDescription = "Hapus")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.submit() }),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { showFilter = true }) {
                Text("Filter")
            }
        }

        if (state.suggestions.isNotEmpty()) {
            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                LazyColumn(Modifier.heightIn(max = 240.dp)) {
                    items(state.suggestions) { tag ->
                        Text(
                            text = tag,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.pickSuggestion(tag) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (state.searchedTerms.isBlank()) "Terbaru" else "Hasil: ${state.searchedTerms}",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = "${state.sort.label} • ${state.time.label} • ${state.media.label}",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        state.error?.let { ErrorState(message = it, onRetry = vm::submit) }

        PostGrid(
            posts = visible,
            onClick = { onPost(it.id) },
            modifier = Modifier.weight(1f),
            footer = {
                when {
                    state.loading -> Box(
                        Modifier.fillMaxWidth().padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }

                    state.hasMore -> OutlinedButton(
                        onClick = vm::loadMore,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Muat lebih banyak")
                    }

                    visible.isEmpty() && state.error == null -> Text(
                        "Tidak ada hasil",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            },
        )
    }
}
