package com.sally.editor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

private const val IMAGE_DEFAULT_MS = 5000L
private val VISUAL_KINDS = setOf(MediaType.VIDEO, MediaType.IMAGE)
private val AUDIO_KINDS = setOf(MediaType.AUDIO)
private val ALL_KINDS = setOf(MediaType.VIDEO, MediaType.IMAGE, MediaType.AUDIO)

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
    var previewImage by mutableStateOf<Bitmap?>(null)
        private set

    private val player: ExoPlayer = ExoPlayer.Builder(app).build()
    private val audioPlayer: ExoPlayer = ExoPlayer.Builder(app).build()
    private var loadedVisualId: String? = null
    private var loadedAudioId: String? = null
    private var imageClipId: String? = null

    val current: Project?
        get() = projects.find { it.id == currentId }

    val selectedClip: Clip?
        get() = current?.layers?.flatMap { it.clips }?.find { it.id == selectedClipId }

    val activeVisual: Clip?
        get() = current?.let { findClip(it, playhead, VISUAL_KINDS) }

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
        resetPreview()
    }

    fun closeProject() {
        playing = false
        player.stop()
        player.clearMediaItems()
        audioPlayer.stop()
        audioPlayer.clearMediaItems()
        resetPreview()
        currentId = null
    }

    private fun resetPreview() {
        loadedVisualId = null
        loadedAudioId = null
        imageClipId = null
        previewImage = null
        player.clearMediaItems()
        audioPlayer.clearMediaItems()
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

    private fun readInfo(uri: Uri, kind: MediaType): MediaInfo? {
        val app = getApplication<Application>()
        if (kind == MediaType.IMAGE) {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            return if (opts.outWidth > 0) MediaInfo(IMAGE_DEFAULT_MS, opts.outWidth, opts.outHeight) else null
        }
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(app, uri)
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

    private fun decodeImage(uri: Uri): Bitmap? {
        val resolver = getApplication<Application>().contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > 1920 || bounds.outHeight / sample > 1920) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    /** Cari posisi awal yang tidak bertabrakan dengan klip lain di layer. */
    private fun freeStart(clips: List<Clip>, desired: Long, len: Long): Long {
        var start = desired
        for (c in clips.sortedBy { it.startMs }) {
            if (start < c.endMs && start + len > c.startMs) start = c.endMs
        }
        return start
    }

    fun addMedia(uri: Uri, kind: MediaType) {
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) { readInfo(uri, kind) } ?: return@launch
            val p = current ?: return@launch
            val clipId = UUID.randomUUID().toString()
            val base = Clip(
                id = clipId,
                uri = uri.toString(),
                name = uri.lastPathSegment ?: kind.label,
                startMs = playhead,
                inMs = 0L,
                durationMs = info.durationMs,
                width = info.width,
                height = info.height,
                kind = kind
            )
            val target = p.layers.find { it.id == selectedLayerId }?.takeIf { it.type == kind }
            if (target == null) {
                val count = p.layers.count { it.type == kind } + 1
                val layer = Layer(
                    id = UUID.randomUUID().toString(),
                    name = "${kind.label} $count",
                    type = kind,
                    clips = listOf(base)
                )
                edit { it.copy(layers = listOf(layer) + it.layers) }
                selectedLayerId = layer.id
            } else {
                edit { p2 ->
                    p2.copy(layers = p2.layers.map { l ->
                        if (l.id == target.id) {
                            l.copy(clips = l.clips + base.copy(
                                startMs = freeStart(l.clips, playhead, info.durationMs)
                            ))
                        } else {
                            l
                        }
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

    /** Pilih klip paling atas di playhead tanpa memindahkan playhead. */
    fun selectAtPlayhead() {
        val p = current ?: return
        val clip = findClip(p, playhead, ALL_KINDS) ?: return
        selectedClipId = clip.id
        selectedLayerId = p.layers.find { l -> l.clips.any { it.id == clip.id } }?.id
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
                } else {
                    l
                }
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
        findClip(p, playhead, VISUAL_KINDS)?.let { if (it.kind == MediaType.VIDEO) player.seekTo(sourcePos(it)) }
        findClip(p, playhead, AUDIO_KINDS)?.let { audioPlayer.seekTo(sourcePos(it)) }
    }

    private fun sourcePos(c: Clip): Long =
        c.inMs + (playhead - c.startMs).coerceIn(0L, c.durationMs)

    /** Klip paling atas (layer visible) dengan jenis tertentu di playhead. */
    private fun findClip(p: Project, t: Long, kinds: Set<MediaType>): Clip? {
        for (layer in p.layers) {
            if (!layer.visible) continue
            val c = layer.clips.find { t >= it.startMs && t < it.endMs && it.kind in kinds }
            if (c != null) return c
        }
        return null
    }

    private fun loadImage(clip: Clip) {
        if (imageClipId == clip.id) return
        imageClipId = clip.id
        previewImage = null
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) { decodeImage(Uri.parse(clip.uri)) }
            if (imageClipId == clip.id) previewImage = bmp
        }
    }

    private fun syncPreview() {
        val p = current
        val visual = p?.let { findClip(it, playhead, VISUAL_KINDS) }
        val audio = p?.let { findClip(it, playhead, AUDIO_KINDS) }

        if (visual?.id != loadedVisualId) {
            loadedVisualId = visual?.id
            if (visual != null && visual.kind == MediaType.VIDEO) {
                player.setMediaItem(MediaItem.fromUri(visual.uri))
                player.prepare()
                player.seekTo(sourcePos(visual))
            } else {
                player.clearMediaItems()
            }
        }
        if (visual != null && visual.kind == MediaType.IMAGE) {
            loadImage(visual)
        } else if (imageClipId != null) {
            imageClipId = null
            previewImage = null
        }

        if (audio?.id != loadedAudioId) {
            loadedAudioId = audio?.id
            if (audio != null) {
                audioPlayer.setMediaItem(MediaItem.fromUri(audio.uri))
                audioPlayer.prepare()
                audioPlayer.seekTo(sourcePos(audio))
            } else {
                audioPlayer.clearMediaItems()
            }
        }

        player.playWhenReady = playing && visual != null && visual.kind == MediaType.VIDEO
        audioPlayer.playWhenReady = playing && audio != null
    }

    override fun onCleared() {
        player.release()
        audioPlayer.release()
    }
}
