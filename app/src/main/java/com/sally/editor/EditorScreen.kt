package com.sally.editor

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectHorizontalDragGestures

private val PX_PER_SEC = 90f
private val ROW_H = 52.dp
private val RULER_H = 22.dp
private val HEADER_W = 124.dp
private val TIMELINE_H = 210.dp

fun msToDp(ms: Long): Dp = (ms / 1000f * PX_PER_SEC).dp

@Composable
fun EditorScreen(vm: AppViewModel, project: Project) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val rowPx = with(density) { ROW_H.toPx() }
    val glView = remember { VideoGlView(context) { surface -> vm.attachSurface(surface) } }
    DisposableEffect(glView) {
        glView.onResume()
        onDispose { glView.onPause() }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.addMedia(uri, MediaType.IMAGE)
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.addMedia(uri, MediaType.VIDEO)
    }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.addMedia(uri, MediaType.AUDIO)
    }

    var showRename by remember { mutableStateOf(false) }
    var showEffects by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var showRender by remember { mutableStateOf(false) }

    val visual = vm.activeVisual
    val selected = vm.selectedClip

    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(Modifier.fillMaxSize()) {
            TopBar(
                title = project.title,
                subtitle = vm.notice ?: "${project.aspect.label} • ${project.fps} fps",
                onBack = { vm.closeProject() },
                onRename = { showRename = true },
                onRender = { showRender = true }
            )

            PreviewArea(
                glView = glView,
                visual = visual,
                image = vm.previewImage,
                aspect = project.aspect,
                empty = project.layers.isEmpty(),
                modifier = Modifier.weight(1f)
            )

            Transport(
                playing = vm.playing,
                current = formatTime(vm.playhead),
                total = formatTime(project.durationMs),
                onToggle = { vm.togglePlay() },
                onStart = { vm.seekTo(0L) }
            )

            TimelinePanel(vm = vm, project = project, rowPx = rowPx)

            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Palette.Panel.copy(alpha = 0.85f))
            ) {
                ToolItem(icon = IconKind.ADD, label = "Tambah", modifier = Modifier.weight(1f)) {
                    showAdd = true
                }
                ToolItem(icon = IconKind.TRIM, label = "Potong", modifier = Modifier.weight(1f)) {
                    vm.splitAtPlayhead()
                }
                ToolItem(
                    icon = IconKind.DUPLICATE,
                    label = "Duplikat",
                    enabled = selected != null,
                    modifier = Modifier.weight(1f)
                ) { vm.duplicateSelected() }
                ToolItem(
                    icon = IconKind.DELETE,
                    label = "Hapus",
                    enabled = selected != null,
                    modifier = Modifier.weight(1f)
                ) { vm.deleteSelected() }
                val muted = selected?.muted == true
                ToolItem(
                    icon = if (muted) IconKind.SPEAKER else IconKind.MUTE,
                    label = if (muted) "Bunyikan" else "Bisukan",
                    enabled = selected?.kind == MediaType.VIDEO,
                    modifier = Modifier.weight(1f)
                ) { vm.toggleMuteSelected() }
                ToolItem(
                    icon = IconKind.EXTRACT,
                    label = "Ekstrak",
                    enabled = selected?.kind == MediaType.VIDEO,
                    modifier = Modifier.weight(1f)
                ) { vm.extractAudioFromSelected() }
                ToolItem(icon = IconKind.EFFECT, label = "Efek", modifier = Modifier.weight(1f)) {
                    if (selected == null) vm.selectAtPlayhead()
                    showEffects = true
                }
            }
        }

        if (showAdd) {
            AddMediaSheet(
                onClose = { showAdd = false },
                onPick = { kind ->
                    showAdd = false
                    when (kind) {
                        MediaType.IMAGE -> pickImage.launch("image/*")
                        MediaType.VIDEO -> pickVideo.launch("video/*")
                        MediaType.AUDIO -> pickAudio.launch("audio/*")
                    }
                }
            )
        }

        if (showEffects) {
            EffectsSheet(vm = vm, clip = vm.selectedClip, onClose = { showEffects = false })
        }
    }

    if (showRender) {
        RenderDialog(vm = vm, project = project, onDismiss = { showRender = false })
    }

    if (showRename) {
        RenameDialog(
            initial = project.title,
            onDismiss = { showRename = false },
            onSave = { vm.renameProject(project.id, it) }
        )
    }
}

@Composable
private fun TopBar(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    onRename: () -> Unit,
    onRender: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Ico(
            kind = IconKind.BACK,
            size = 22.dp,
            modifier = Modifier.clickable(onClick = onBack).padding(10.dp)
        )
        Column(
            Modifier
                .weight(1f)
                .clickable(onClick = onRename)
                .padding(horizontal = 6.dp)
        ) {
            Txt(title, size = 15, bold = true, maxLines = 1)
            Txt(subtitle, size = 11, color = Palette.Muted, maxLines = 1)
        }
        Ico(
            kind = IconKind.EXPORT,
            tint = Palette.Text,
            size = 20.dp,
            modifier = Modifier.clickable(onClick = onRender).padding(10.dp)
        )
        Ico(
            kind = IconKind.PENCIL,
            tint = Palette.Muted,
            size = 18.dp,
            modifier = Modifier.clickable(onClick = onRename).padding(10.dp)
        )
    }
}

@Composable
private fun PreviewArea(
    glView: VideoGlView,
    visual: Clip?,
    image: Bitmap?,
    aspect: AspectRatio,
    empty: Boolean,
    modifier: Modifier
) {
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // Hitung ukuran 16:9 (atau rasio lain) yang muat di area, supaya SurfaceView
        // tidak meluber dan menutupi panel di atasnya.
        val fitW = minOf(maxWidth.value, maxHeight.value * aspect.ratio)
        val w = fitW.dp
        val h = (fitW / aspect.ratio).dp
        Box(Modifier.size(w, h).background(Color.Black)) {
            AndroidView(
                factory = { glView },
                update = { view -> applyPreview(view, visual, image) },
                modifier = Modifier.fillMaxSize()
            )
            if (empty) {
                Txt(
                    "Ketuk + untuk menambah media",
                    size = 13,
                    color = Palette.Muted,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
    }
}

private fun applyPreview(view: VideoGlView, clip: Clip?, image: Bitmap?) {
    val r = view.renderer
    val isImage = clip != null && clip.kind == MediaType.IMAGE
    r.active = clip != null
    r.imageMode = isImage
    r.image = if (isImage) image else null
    if (clip != null) {
        r.videoW = clip.width.toFloat()
        r.videoH = clip.height.toFloat()
    }
    r.params = effectArray(clip)
    view.requestRender()
}

/** Durasi saat ini di kiri play/pause, total durasi di kanan. */
@Composable
private fun Transport(
    playing: Boolean,
    current: String,
    total: String,
    onToggle: () -> Unit,
    onStart: () -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(horizontal = 16.dp)
    ) {
        Ico(
            kind = IconKind.SKIP_START,
            size = 22.dp,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .clickable(onClick = onStart)
                .padding(8.dp)
        )
        Row(
            Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Txt(current, size = 13, color = Palette.Muted)
            Spacer(Modifier.width(14.dp))
            Ico(
                kind = if (playing) IconKind.PAUSE else IconKind.PLAY,
                tint = Palette.Text,
                size = 34.dp,
                modifier = Modifier
                    .clickable(onClick = onToggle)
                    .padding(4.dp)
            )
            Spacer(Modifier.width(14.dp))
            Txt(total, size = 13, color = Palette.Muted)
        }
    }
}

/**
 * Timeline dengan playhead tetap di tengah layar. Yang bergerak adalah isi timeline:
 * saat diputar, atau saat di-drag. Header layer melayang di sisi kiri.
 */
@Composable
private fun TimelinePanel(vm: AppViewModel, project: Project, rowPx: Float) {
    val density = LocalDensity.current
    val vScroll = rememberScrollState()
    val totalH = RULER_H + ROW_H * project.layers.size.toFloat()
    val contentW = msToDp(project.durationMs)

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(TIMELINE_H)
            .background(Palette.Timeline)
            .clipToBounds()
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        // Jari ke kanan = isi timeline ikut ke kanan = waktu mundur
                        vm.scrubBy(-(dragAmount / density.density) / PX_PER_SEC * 1000f)
                    }
                )
            }
    ) {
        val centerDp = maxWidth / 2f

        // Isi timeline (ruler + lane), bergeser sesuai playhead
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(vScroll)
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(totalH)
            ) {
                Column(
                    Modifier
                        .offset(x = centerDp - msToDp(vm.playhead))
                        .width(contentW)
                        .height(totalH)
                ) {
                    Ruler(totalMs = project.durationMs, width = contentW)
                    project.layers.forEachIndexed { index, layer ->
                        LayerLane(
                            vm = vm,
                            layer = layer,
                            tint = Palette.LayerColors[index % Palette.LayerColors.size],
                            width = contentW
                        )
                    }
                }
            }
        }

        // Header layer melayang di kiri (ikut scroll vertikal)
        Column(
            Modifier
                .align(Alignment.TopStart)
                .width(HEADER_W)
                .fillMaxHeight()
                .background(Palette.Bg.copy(alpha = 0.9f))
                .verticalScroll(vScroll)
        ) {
            Box(Modifier.width(HEADER_W).height(RULER_H))
            project.layers.forEachIndexed { index, layer ->
                key(layer.id) {
                    LayerHeader(
                        vm = vm,
                        layer = layer,
                        tint = Palette.LayerColors[index % Palette.LayerColors.size],
                        selected = layer.id == vm.selectedLayerId,
                        rowPx = rowPx
                    )
                }
            }
        }

        // Garis playhead tepat di tengah layar
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset(x = centerDp - 1.dp)
                .width(2.dp)
                .fillMaxHeight()
                .background(Palette.Accent)
        )
    }
}

@Composable
private fun Ruler(totalMs: Long, width: Dp) {
    Box(Modifier.width(width).height(RULER_H)) {
        Canvas(Modifier.fillMaxSize()) {
            for (s in 0..(totalMs / 1000L).toInt()) {
                val x = (s * PX_PER_SEC).dp.toPx()
                drawLine(
                    color = Palette.Muted,
                    start = Offset(x, size.height - 6.dp.toPx()),
                    end = Offset(x, size.height),
                    strokeWidth = 1.dp.toPx()
                )
            }
        }
        for (s in 0..(totalMs / 1000L).toInt()) {
            Txt(
                "${s}s",
                size = 10,
                color = Palette.Muted,
                modifier = Modifier.offset(x = msToDp(s * 1000L) + 4.dp, y = 4.dp)
            )
        }
    }
}

/** Header layer: thumbnail kecil, nama, dan ikon. Tahan lama lalu geser untuk mengubah urutan layer. */
@Composable
private fun LayerHeader(vm: AppViewModel, layer: Layer, tint: Color, selected: Boolean, rowPx: Float) {
    val density = LocalDensity.current
    var drag by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }

    val firstClip = layer.clips.minByOrNull { it.startMs }
    LaunchedEffect(firstClip?.id) {
        if (firstClip != null) vm.ensureThumb(firstClip)
    }
    val thumb = firstClip?.let { vm.clipThumbs[it.id] }

    Row(
        Modifier
            .offset(y = with(density) { drag.toDp() })
            .width(HEADER_W)
            .height(ROW_H)
            .background(if (selected || dragging) Palette.Card else Palette.Timeline)
            .pointerInput(layer.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        dragging = true
                        drag = 0f
                    },
                    onDragEnd = {
                        dragging = false
                        drag = 0f
                    },
                    onDragCancel = {
                        dragging = false
                        drag = 0f
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        drag += amount.y
                        while (drag > rowPx / 2f && vm.moveLayer(layer.id, 1)) drag -= rowPx
                        while (drag < -rowPx / 2f && vm.moveLayer(layer.id, -1)) drag += rowPx
                    }
                )
            }
            .clickable { vm.selectLayer(layer.id) }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Palette.Card),
            contentAlignment = Alignment.Center
        ) {
            if (thumb != null) {
                Image(
                    bitmap = thumb,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Ico(kind = iconFor(layer.type), tint = tint, size = 16.dp)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Txt(layer.name, size = 11, bold = true, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Ico(
                    kind = if (layer.visible) IconKind.EYE else IconKind.EYE_OFF,
                    tint = Palette.Muted,
                    size = 16.dp,
                    modifier = Modifier.clickable { vm.toggleLayerVisible(layer.id) }
                )
                Ico(
                    kind = IconKind.CLOSE,
                    tint = Palette.Danger,
                    size = 16.dp,
                    modifier = Modifier.clickable { vm.deleteLayer(layer.id) }
                )
            }
        }
    }
}

@Composable
private fun LayerLane(vm: AppViewModel, layer: Layer, tint: Color, width: Dp) {
    Box(
        Modifier
            .width(width)
            .height(ROW_H)
    ) {
        layer.clips.forEach { c ->
            val isSelected = c.id == vm.selectedClipId
            val barColor = if (layer.visible) tint else tint.copy(alpha = 0.35f)
            Box(
                Modifier
                    .offset(x = msToDp(c.startMs), y = 6.dp)
                    .width(msToDp(c.durationMs))
                    .height(ROW_H - 12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(barColor)
                    .border(
                        if (isSelected) 2.dp else 0.dp,
                        Palette.Text,
                        RoundedCornerShape(6.dp)
                    )
                    .clickable { vm.selectClip(c.id) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Txt(c.name, size = 10, bold = true, maxLines = 1, color = Palette.Bg)
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(1.dp)
                .background(Palette.Stroke)
        )
    }
}

@Composable
private fun AddMediaSheet(onClose: () -> Unit, onPick: (MediaType) -> Unit) {
    SheetScaffold(onClose = onClose) {
        Txt("Tambah media", size = 16, bold = true)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            MediaTile(IconKind.IMAGE, "Gambar") { onPick(MediaType.IMAGE) }
            MediaTile(IconKind.VIDEO, "Video") { onPick(MediaType.VIDEO) }
            MediaTile(IconKind.AUDIO, "Audio") { onPick(MediaType.AUDIO) }
        }
    }
}

@Composable
private fun MediaTile(icon: IconKind, label: String, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.Card)
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Ico(kind = icon, tint = Palette.Accent, size = 32.dp)
        Txt(label, size = 13)
    }
}

@Composable
private fun EffectsSheet(vm: AppViewModel, clip: Clip?, onClose: () -> Unit) {
    SheetScaffold(onClose = onClose) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Txt("Efek", size = 18, bold = true, modifier = Modifier.weight(1f))
            Ico(
                kind = IconKind.CLOSE,
                tint = Palette.Muted,
                size = 20.dp,
                modifier = Modifier.clickable(onClick = onClose)
            )
        }
        Spacer(Modifier.height(12.dp))

        when {
            clip == null -> Txt(
                "Tidak ada klip di playhead. Geser playhead ke klip dulu.",
                size = 14,
                color = Palette.Muted
            )
            clip.kind == MediaType.AUDIO -> Txt(
                "Klip audio tidak punya efek visual.",
                size = 14,
                color = Palette.Muted
            )
            else -> {
                for ((kind, value) in clip.effects) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(kind.label, size = 14, modifier = Modifier.weight(1f))
                        Txt("%.2f".format(value), size = 12, color = Palette.Muted)
                        Spacer(Modifier.width(12.dp))
                        Ico(
                            kind = IconKind.CLOSE,
                            tint = Palette.Danger,
                            size = 16.dp,
                            modifier = Modifier.clickable { vm.removeEffect(kind) }
                        )
                    }
                    ValueSlider(
                        value = value,
                        min = kind.min,
                        max = kind.max,
                        onChange = { vm.setEffect(kind, it) }
                    )
                    Spacer(Modifier.height(12.dp))
                }

                val available = EffectKind.entries.filter { it !in clip.effects }
                Txt("Tambah efek", size = 12, color = Palette.Muted)
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    available.forEach { kind ->
                        ChipButton(text = "+ ${kind.label}", onClick = { vm.addEffect(kind) })
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderDialog(vm: AppViewModel, project: Project, onDismiss: () -> Unit) {
    val (w, h) = outputSizeFor(project.aspect)
    Dialog(onDismissRequest = { if (!vm.exporting) onDismiss() }) {
        DialogCard {
            Txt("Render video", size = 18, bold = true)
            Spacer(Modifier.height(8.dp))
            Txt("${w}x$h • ${project.fps} fps • ${formatTime(project.durationMs)}", size = 13, color = Palette.Muted)
            Spacer(Modifier.height(6.dp))
            Txt(
                "Hasil berupa MP4 (H.264) tanpa audio. Render berjalan frame per frame, jadi bisa butuh waktu.",
                size = 12,
                color = Palette.Muted
            )
            if (vm.exporting) {
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Palette.Stroke)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(vm.exportProgress.coerceIn(0f, 1f))
                            .height(6.dp)
                            .background(Palette.Accent)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Txt("${(vm.exportProgress * 100f).toInt()}%", size = 12, color = Palette.Muted)
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (vm.exporting) {
                    TextAction("Batalkan") { vm.cancelExport() }
                } else {
                    TextAction("Tutup") { onDismiss() }
                    TextAction("Render", primary = true) { vm.startExport() }
                }
            }
        }
    }
}
