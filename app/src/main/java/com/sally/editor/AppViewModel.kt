package com.sally.editor

import android.app.Application
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class AppViewModel(app: Application) : AndroidViewModel(app) {

    val projects = mutableStateListOf<Project>()

    var currentId by mutableStateOf<String?>(null)
        private set
    var selectedLayerId by mutableStateOf<String?>(null)
        private set
    var selectedClipId by mutableStateOf<String?>(null)
        private set
    var playhead by mutableLongStateOf(0L)
        private set
    var playing by mutableStateOf(false)
        private set

    private val player: ExoPlayer = ExoPlayer.Builder(app).build()
    private var loadedClipId: String? = null

    val current: Project?
        get() = projects.find { it.id == currentId }

    val selectedClip: Clip?
        get() = current?.layers?.flatMap { it.clips }?.find { it.id == selectedClipId }

    val activeClip: Clip?
        get() = current?.let { activeClipAt(it, playhead) }

    init {
        viewModelScope.launch {
            var last = System.currentTimeMillis()
            while (isActive) {
                delay(16)
                val now = System.currentTimeMillis()
                if (playing) {
                    val p = current
                    val next = playhead + (now - last)
                    if (p == null || next >= p.durationMs) {
                        playhead = p?.durationMs ?: 0L
                        playing = false
                    } else {
                        playhead = next
                    }
                }
                last = now
                syncPreview()
            }
        }
    }

    // ---------- Proyek ----------

    fun createProject(title: String, aspect: AspectRatio, fps: Int) {
        val project = Project(
            id = UUID.randomUUID().toString(),
            title = title.trim().ifBlank { "Proyek tanpa judul" },
            aspect = aspect,
            fps = fps
        )
        projects.add(0, project)
    }

    fun renameProject(id: String, title: String) {
        val idx = projects.indexOfFirst { it.id == id }
        if (idx >= 0 && title.isNotBlank()) {
            projects[idx] = projects[idx].copy(title = title.trim())
        }
    }

    fun openProject(id: String) {
        currentId = id
        playing = false
        playhead = 0L
        selectedLayerId = null
        selectedClipId = null
        loadedClipId = null
        player.clearMediaItems()
    }

    fun closeProject() {
        playing = false
        player.stop()
        player.clearMediaItems()
        loadedClipId = null
        currentId = null
    }

    private fun edit(transform: (Project) -> Project) {
        val p = current ?: return
        val idx = projects.indexOfFirst { it.id == p.id }
        if (idx >= 0) projects[idx] = transform(p)
    }

    private fun mapClip(clipId: String, f: (Clip) -> Clip) = edit { p ->
        p.copy(layers = p.layers.map { l ->
            l.copy(clips = l.clips.map { if (it.id == clipId) f(it) else it })
        })
    }

    // ---------- Layer ----------

    fun addLayer() {
        val p = current ?: return
        val layer = Layer(UUID.randomUUID().toString(), "Layer ${p.layers.size + 1}")
        edit { it.copy(layers = listOf(layer) + it.layers) }
        selectedLayerId = layer.id
    }

    fun selectLayer(id: String) {
        selectedLayerId = id
    }

    fun toggleLayerVisible(id: String) = edit { p ->
        p.copy(layers = p.layers.map { if (it.id == id) it.copy(visible = !it.visible) else it })
    }

    fun moveLayer(id: String, delta: Int) = edit { p ->
        val list = p.layers.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = i + delta
        if (i >= 0 && j in list.indices) {
            val tmp = list[i]
            list[i] = list[j]
            list[j] = tmp
        }
        p.copy(layers = list)
    }

    fun deleteLayer(id: String) {
        edit { p -> p.copy(layers = p.layers.filter { it.id != id }) }
        if (selectedLayerId == id) selectedLayerId = null
        if (selectedClip == null) selectedClipId = null
    }

    // ---------- Media & klip ----------

    private data class MediaInfo(val durationMs: Long, val width: Int, val height: Int)

    private fun readInfo(uri: Uri): MediaInfo? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(getApplication(), uri)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: return null
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720
            MediaInfo(dur, w, h)
        } catch (e: Exception) {
            null
        } finally {
            r.release()
        }
    }

    /** Cari posisi awal yang tidak bertabrakan dengan klip lain di layer. */
    private fun freeStart(clips: List<Clip>, desired: Long, len: Long): Long {
        var start = desired
        for (c in clips.sortedBy { it.startMs }) {
            if (start < c.endMs && start + len > c.startMs) start = c.endMs
        }
        return start
    }

    fun addMedia(uri: Uri) {
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) { readInfo(uri) } ?: return@launch
            val p = current ?: return@launch
            val clipId = UUID.randomUUID().toString()
            val target = p.layers.find { it.id == selectedLayerId } ?: p.layers.firstOrNull()
            val base = Clip(
                id = clipId,
                uri = uri.toString(),
                name = uri.lastPathSegment ?: "Video",
                startMs = playhead,
                inMs = 0L,
                durationMs = info.durationMs,
                width = info.width,
                height = info.height
            )
            if (target == null) {
                val layer = Layer(UUID.randomUUID().toString(), "Layer 1", clips = listOf(base))
                edit { it.copy(layers = listOf(layer)) }
                selectedLayerId = layer.id
            } else {
                edit { p2 ->
                    p2.copy(layers = p2.layers.map { l ->
                        if (l.id == target.id) {
                            l.copy(clips = l.clips + base.copy(
                                startMs = freeStart(l.clips, playhead, info.durationMs)
                            ))
                        } else l
                    })
                }
                selectedLayerId = target.id
            }
            selectedClipId = clipId
        }
    }

    fun selectClip(clipId: String) {
        val p = current ?: return
        val layer = p.layers.find { l -> l.clips.any { it.id == clipId } } ?: return
        val clip = layer.clips.first { it.id == clipId }
        selectedClipId = clipId
        selectedLayerId = layer.id
        seekTo(clip.startMs)
    }

    fun splitAtPlayhead() {
        val t = playhead
        val onlyLayer = selectedLayerId
        edit { p ->
            p.copy(layers = p.layers.map { layer ->
                if (onlyLayer != null && layer.id != onlyLayer) {
                    layer
                } else {
                    layer.copy(clips = layer.clips.flatMap { c ->
                        if (t > c.startMs && t < c.endMs) {
                            val off = t - c.startMs
                            listOf(
                                c.copy(durationMs = off),
                                c.copy(
                                    id = UUID.randomUUID().toString(),
                                    startMs = t,
                                    inMs = c.inMs + off,
                                    durationMs = c.durationMs - off
                                )
                            )
                        } else {
                            listOf(c)
                        }
                    })
                }
            })
        }
    }

    fun duplicateSelected() {
        val clip = selectedClip ?: return
        val layer = current?.layers?.find { l -> l.clips.any { it.id == clip.id } } ?: return
        val newId = UUID.randomUUID().toString()
        edit { p ->
            p.copy(layers = p.layers.map { l ->
                if (l.id == layer.id) {
                    l.copy(clips = l.clips + clip.copy(
                        id = newId,
                        startMs = freeStart(l.clips, clip.endMs, clip.durationMs)
                    ))
                } else l
            })
        }
        selectedClipId = newId
    }

    fun deleteSelected() {
        val id = selectedClipId ?: return
        edit { p -> p.copy(layers = p.layers.map { l -> l.copy(clips = l.clips.filter { it.id != id }) }) }
        selectedClipId = null
    }

    // ---------- Efek ----------

    fun addEffect(kind: EffectKind) = setEffect(kind, kind.initial)

    fun setEffect(kind: EffectKind, value: Float) {
        val id = selectedClipId ?: return
        mapClip(id) { it.copy(effects = it.effects + (kind to value)) }
    }

    fun removeEffect(kind: EffectKind) {
        val id = selectedClipId ?: return
        mapClip(id) { it.copy(effects = it.effects - kind) }
    }

    // ---------- Playback ----------

    fun attachSurface(surface: Surface) {
        player.setVideoSurface(surface)
    }

    fun togglePlay() {
        val p = current ?: return
        if (playing) {
            playing = false
            return
        }
        if (p.durationMs == 0L) return
        if (playhead >= p.durationMs) playhead = 0L
        playing = true
    }

    fun seekTo(ms: Long) {
        val p = current ?: return
        val frame = 1000L / p.fps
        playhead = (ms.coerceIn(0L, p.durationMs) / frame) * frame
        syncPreview()
        activeClip?.let { player.seekTo(sourcePos(it)) }
    }

    private fun sourcePos(c: Clip): Long =
        c.inMs + (playhead - c.startMs).coerceIn(0L, c.durationMs)

    /** Klip paling atas (layer visible) yang berada di playhead. */
    private fun activeClipAt(p: Project, t: Long): Clip? {
        for (layer in p.layers) {
            if (!layer.visible) continue
            val c = layer.clips.find { t >= it.startMs && t < it.endMs }
            if (c != null) return c
        }
        return null
    }

    private fun syncPreview() {
        val clip = activeClip
        if (clip?.id != loadedClipId) {
            loadedClipId = clip?.id
            if (clip == null) {
                player.clearMediaItems()
            } else {
                player.setMediaItem(MediaItem.fromUri(clip.uri))
                player.prepare()
                player.seekTo(sourcePos(clip))
            }
        }
        player.playWhenReady = playing && clip != null
    }

    override fun onCleared() {
        player.release()
    }
}
