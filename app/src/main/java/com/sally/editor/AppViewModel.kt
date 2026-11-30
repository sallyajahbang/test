package com.sally.editor

import android.app.Application
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.util.Log
import android.view.Surface
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID

private const val IMAGE_DEFAULT_MS = 5000L
private const val LOG_TAG = "Sally"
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
    var notice by mutableStateOf<String?>(null)
        private set

    val clipThumbs = mutableStateMapOf<String, ImageBitmap>()
    private val thumbsPending = HashSet<String>()

    private val player: ExoPlayer = ExoPlayer.Builder(app).build()
    private val audioPlayer: ExoPlayer = ExoPlayer.Builder(app).build()
    private var loadedVisualId: String? = null
    private var loadedAudioId: String? = null
    private var imageClipId: String? = null
    private var dirty = false
    private var scrubAcc = 0f

    var exporting by mutableStateOf(false)
        private set
    var exportProgress by mutableFloatStateOf(0f)
        private set
    private var exportWorker: ProjectExporter? = null

    val current: Project?
        get() = projects.find { it.id == currentId }

    val selectedClip: Clip?
        get() = current?.layers?.flatMap { it.clips }?.find { it.id == selectedClipId }

    val activeVisual: Clip?
        get() = current?.let { findClip(it, playhead, VISUAL_KINDS) }

    init {
        projects.addAll(ProjectStore.loadAll(app).sortedByDescending { it.updatedAt })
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
                try {
                    syncPreview()
                } catch (e: Exception) {
                    Log.e(LOG_TAG, "Sinkron preview gagal", e)
                }
            }
        }
    }

    private fun say(msg: String) {
        notice = msg
        viewModelScope.launch {
            delay(2500)
            if (notice == msg) notice = null
        }
    }

    // ---------- Proyek ----------

    fun createProject(title: String, aspect: AspectRatio, fps: Int) {
        val project = Project(
            id = UUID.randomUUID().toString(),
            title = title.trim().ifBlank { "Proyek tanpa judul" },
            aspect = aspect,
            fps = fps,
            updatedAt = System.currentTimeMillis()
        )
        projects.add(0, project)
        ProjectStore.save(getApplication(), project)
    }

    fun renameProject(id: String, title: String) {
        val idx = projects.indexOfFirst { it.id == id }
        if (idx >= 0 && title.isNotBlank()) {
            val updated = projects[idx].copy(title = title.trim(), updatedAt = System.currentTimeMillis())
            projects[idx] = updated
            ProjectStore.save(getApplication(), updated)
        }
    }

    fun openProject(id: String) {
        currentId = id
        playing = false
        playhead = 0L
        selectedLayerId = null
        selectedClipId = null
        dirty = false
        resetPreview()
    }

    /** Simpan proyek yang sedang dibuka ke disk (dipanggil saat pause/keluar). */
    fun saveCurrent() {
        val p = current ?: return
        if (!dirty) return
        dirty = false
        val stamped = p.copy(updatedAt = System.currentTimeMillis())
        val idx = projects.indexOfFirst { it.id == p.id }
        if (idx >= 0) projects[idx] = stamped
        ProjectStore.save(getApplication(), stamped)
    }

    fun closeProject() {
        saveCurrent()
        val p = current
        playing = false
        player.stop()
        player.clearMediaItems()
        audioPlayer.stop()
        audioPlayer.clearMediaItems()
        resetPreview()
        currentId = null
        if (p != null) makeProjectThumb(p)
    }

    private fun resetPreview() {
        loadedVisualId = null
        loadedAudioId = null
        imageClipId = null
        previewImage = null
        player.clearMediaItems()
        audioPlayer.clearMediaItems()
    }

    private fun makeProjectThumb(p: Project) {
        val visual = p.layers.flatMap { it.clips }
            .filter { it.kind != MediaType.AUDIO }
            .minByOrNull { it.startMs } ?: return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                val bmp = makeThumb(visual, 360) ?: return@withContext false
                ProjectStore.thumbFile(getApplication(), p.id).outputStream().use {
                    bmp.compress(Bitmap.CompressFormat.PNG, 90, it)
                }
                true
            }
            if (ok) {
                val idx = projects.indexOfFirst { it.id == p.id }
                if (idx >= 0) projects[idx] = projects[idx].copy(updatedAt = System.currentTimeMillis())
            }
        }
    }

    private fun edit(transform: (Project) -> Project) {
        val p = current ?: return
        val idx = projects.indexOfFirst { it.id == p.id }
        if (idx >= 0) {
            projects[idx] = transform(p)
            dirty = true
        }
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

    /** Pindahkan layer naik (-1) atau turun (+1). Mengembalikan false jika sudah di batas. */
    fun moveLayer(id: String, delta: Int): Boolean {
        val p = current ?: return false
        val list = p.layers.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in list.indices) return false
        val tmp = list[i]
        list[i] = list[j]
        list[j] = tmp
        edit { it.copy(layers = list) }
        return true
    }

    fun deleteLayer(id: String) {
        edit { p -> p.copy(layers = p.layers.filter { it.id != id }) }
        if (selectedLayerId == id) selectedLayerId = null
        if (selectedClip == null) selectedClipId = null
    }

    // ---------- Media & klip ----------

    private data class MediaInfo(val durationMs: Long, val width: Int, val height: Int)

    /** Salin file ke penyimpanan app agar tetap bisa dibuka setelah aplikasi ditutup. */
    private fun copyToStorage(uri: Uri, kind: MediaType): Uri? {
        val app = getApplication<Application>()
        val mime = app.contentResolver.getType(uri)
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: when (kind) {
            MediaType.IMAGE -> "jpg"
            MediaType.VIDEO -> "mp4"
            MediaType.AUDIO -> "m4a"
        }
        val out = File(ProjectStore.mediaDir(app), "${UUID.randomUUID()}.$ext")
        val input = app.contentResolver.openInputStream(uri) ?: return null
        input.use { src -> out.outputStream().use { dst -> src.copyTo(dst) } }
        return Uri.fromFile(out)
    }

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

    private fun decodeImage(uri: Uri, maxSide: Int = 1920): Bitmap? {
        val resolver = getApplication<Application>().contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > maxSide || bounds.outHeight / sample > maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun scaleDown(src: Bitmap, maxPx: Int): Bitmap {
        val s = maxOf(src.width, src.height).toFloat()
        if (s <= maxPx) return src
        val f = maxPx / s
        return Bitmap.createScaledBitmap(
            src,
            (src.width * f).toInt().coerceAtLeast(1),
            (src.height * f).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun makeThumb(clip: Clip, maxPx: Int): Bitmap? {
        val app = getApplication<Application>()
        val uri = Uri.parse(clip.uri)
        return when (clip.kind) {
            MediaType.IMAGE -> decodeImage(uri, maxPx)
            MediaType.VIDEO -> {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(app, uri)
                    val frame = r.getFrameAtTime(clip.inMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: return null
                    scaleDown(frame, maxPx)
                } catch (e: Exception) {
                    null
                } finally {
                    r.release()
                }
            }
            MediaType.AUDIO -> null
        }
    }

    /** Muat thumbnail klip untuk header layer (cache di memori). */
    fun ensureThumb(clip: Clip) {
        if (clip.kind == MediaType.AUDIO || clipThumbs.containsKey(clip.id) || !thumbsPending.add(clip.id)) return
        viewModelScope.launch {
            try {
                val bmp = withContext(Dispatchers.IO) { runCatching { makeThumb(clip, 120) }.getOrNull() }
                if (bmp != null) clipThumbs[clip.id] = bmp.asImageBitmap()
            } finally {
                thumbsPending.remove(clip.id)
            }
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

    fun addMedia(uri: Uri, kind: MediaType) {
        viewModelScope.launch {
            try {
                addMediaInternal(uri, kind)
            } catch (e: Exception) {
                Log.e(LOG_TAG, "Gagal menambah media", e)
                say("Gagal menambah ${kind.label.lowercase()}")
            }
        }
    }

    private suspend fun addMediaInternal(uri: Uri, kind: MediaType) {
        val local = withContext(Dispatchers.IO) { copyToStorage(uri, kind) }
        if (local == null) {
            say("Gagal membaca file")
            return
        }
        val info = withContext(Dispatchers.IO) { readInfo(local, kind) }
        if (info == null) {
            say("Format file tidak didukung")
            return
        }
        val p = current ?: return
        val clipId = UUID.randomUUID().toString()
        val base = Clip(
            id = clipId,
            uri = local.toString(),
            name = uri.lastPathSegment?.substringAfterLast('/') ?: kind.label,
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

    /** Hapus klip terpilih. Layer yang jadi kosong ikut dihapus. */
    fun deleteSelected() {
        val id = selectedClipId ?: return
        edit { p ->
            p.copy(layers = p.layers
                .map { l -> l.copy(clips = l.clips.filter { it.id != id }) }
                .filter { it.clips.isNotEmpty() })
        }
        selectedClipId = null
        selectedLayerId = null
    }

    fun toggleMuteSelected() {
        val id = selectedClipId ?: return
        mapClip(id) { it.copy(muted = !it.muted) }
    }

    /** Ambil track audio dari klip video jadi layer audio baru (file m4a di penyimpanan app). */
    fun extractAudioFromSelected() {
        val clip = selectedClip ?: return
        if (clip.kind != MediaType.VIDEO) {
            say("Pilih klip video dulu")
            return
        }
        viewModelScope.launch {
            val out = File(ProjectStore.mediaDir(getApplication()), "${UUID.randomUUID()}.m4a")
            val ok = withContext(Dispatchers.IO) { extractAudioTrack(Uri.parse(clip.uri), out) }
            if (!ok) {
                out.delete()
                say("Video ini tidak punya audio yang bisa diekstrak")
                return@launch
            }
            val audioClip = Clip(
                id = UUID.randomUUID().toString(),
                uri = Uri.fromFile(out).toString(),
                name = "${clip.name} (audio)",
                startMs = clip.startMs,
                inMs = clip.inMs,
                durationMs = clip.durationMs,
                width = 0,
                height = 0,
                kind = MediaType.AUDIO
            )
            val count = (current?.layers?.count { it.type == MediaType.AUDIO } ?: 0) + 1
            val layer = Layer(
                id = UUID.randomUUID().toString(),
                name = "Audio $count",
                type = MediaType.AUDIO,
                clips = listOf(audioClip)
            )
            edit { it.copy(layers = listOf(layer) + it.layers) }
            selectedLayerId = layer.id
            selectedClipId = audioClip.id
            say("Audio berhasil diekstrak")
        }
    }

    private fun extractAudioTrack(uri: Uri, out: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(getApplication<Application>(), uri, null)
            var track = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    track = i
                    break
                }
            }
            if (track < 0) return false
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val dst = muxer.addTrack(format)
                muxer.start()
                val buffer = ByteBuffer.allocate(1 shl 20)
                val info = MediaCodec.BufferInfo()
                while (true) {
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = extractor.sampleTime
                    info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else {
                        0
                    }
                    muxer.writeSampleData(dst, buffer, info)
                    extractor.advance()
                }
                muxer.stop()
                true
            } finally {
                muxer.release()
            }
        } catch (e: Exception) {
            false
        } finally {
            extractor.release()
        }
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

    fun seekTo(ms: Long, snap: Boolean = true) {
        val p = current ?: return
        val target = ms.coerceIn(0L, p.durationMs)
        playhead = if (snap) {
            val frame = 1000L / p.fps
            (target / frame) * frame
        } else {
            target
        }
        syncPreview()
        findClip(p, playhead, VISUAL_KINDS)?.let { if (it.kind == MediaType.VIDEO) player.seekTo(sourcePos(it)) }
        findClip(p, playhead, AUDIO_KINDS)?.let { audioPlayer.seekTo(sourcePos(it)) }
    }

    /** Geser playhead dengan drag di timeline (delta dalam milidetik, boleh pecahan). */
    fun scrubBy(deltaMs: Float) {
        scrubAcc += deltaMs
        val whole = scrubAcc.toLong()
        if (whole == 0L) return
        scrubAcc -= whole
        seekTo(playhead + whole, snap = false)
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
            val bmp = withContext(Dispatchers.IO) { runCatching { decodeImage(Uri.parse(clip.uri)) }.getOrNull() }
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

        player.volume = if (visual?.muted == true) 0f else 1f
        player.playWhenReady = playing && visual != null && visual.kind == MediaType.VIDEO
        audioPlayer.playWhenReady = playing && audio != null
    }

    fun startExport() {
        val p = current ?: return
        if (exporting) return
        if (p.durationMs <= 0L) {
            say("Timeline kosong, tidak ada yang bisa dirender")
            return
        }
        saveCurrent()
        val app = getApplication<Application>()
        val worker = ProjectExporter(app)
        exportWorker = worker
        exporting = true
        exportProgress = 0f
        viewModelScope.launch {
            val dir = app.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: app.filesDir
            val file = File(dir, "render_${System.currentTimeMillis()}.mp4")
            val ok = withContext(Dispatchers.IO) {
                worker.export(p, file) { pr -> viewModelScope.launch { exportProgress = pr } }
            }
            exporting = false
            exportWorker = null
            if (ok) {
                val inGallery = withContext(Dispatchers.IO) { publishVideo(file, p.title) }
                say(if (inGallery) "Video tersimpan di Movies/Sally" else "Video tersimpan di ${file.absolutePath}")
            } else {
                file.delete()
                say(if (worker.cancelled) "Render dibatalkan" else "Render gagal")
            }
        }
    }

    fun cancelExport() {
        exportWorker?.cancelled = true
    }

    /** Salin hasil render ke galeri (Movies/Sally). Hanya Android 10 ke atas. */
    private fun publishVideo(file: File, title: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val resolver = getApplication<Application>().contentResolver
        val safeTitle = title.replace(Regex("[^A-Za-z0-9 _-]"), "_").ifBlank { "video" }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${safeTitle}_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Sally")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        val out = resolver.openOutputStream(uri) ?: return false
        out.use { o -> file.inputStream().use { i -> i.copyTo(o) } }
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        file.delete()
        return true
    }

    override fun onCleared() {
        saveCurrent()
        player.release()
        audioPlayer.release()
    }
}
