package com.sally.editor

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private val PX_PER_SEC = 90f
private val ROW_H = 52.dp
private val RULER_H = 26.dp
private val HEADER_W = 116.dp
private val TIMELINE_H = 220.dp

fun msToDp(ms: Long): Dp = (ms / 1000f * PX_PER_SEC).dp

@Composable
fun EditorScreen(vm: AppViewModel, project: Project) {
    val context = LocalContext.current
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
                subtitle = "${project.aspect.label} • ${project.fps} fps",
                onBack = { vm.closeProject() },
                onRename = { showRename = true }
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

            TimelinePanel(vm = vm, project = project)

            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Palette.Panel)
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

    if (showRename) {
        RenameDialog(
            initial = project.title,
            onDismiss = { showRename = false },
            onSave = { vm.renameProject(project.id, it) }
        )
    }
}

@Composable
private fun TopBar(title: String, subtitle: String, onBack: () -> Unit, onRename: () -> Unit) {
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
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(aspect.ratio).background(Color.Black)) {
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
        Ico(
            kind = if (playing) IconKind.PAUSE else IconKind.PLAY,
            tint = Palette.Text,
            size = 34.dp,
            modifier = Modifier
                .align(Alignment.Center)
                .clickable(onClick = onToggle)
                .padding(6.dp)
        )
        Txt(
            "$current / $total",
            size = 12,
            color = Palette.Muted,
            modifier = Modifier.align(Alignment.CenterEnd)
        )
    }
}

@Composable
private fun TimelinePanel(vm: AppViewModel, project: Project) {
    val density = LocalDensity.current
    val totalMs = maxOf(project.durationMs + 10_000L, 30_000L)
    val contentW = msToDp(totalMs)
    val totalH = RULER_H + ROW_H * project.layers.size.toFloat()
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()
    val onSeek: (Float) -> Unit = { px ->
        vm.seekTo(((px / density.density) / PX_PER_SEC * 1000f).toLong())
    }

    Column(
        Modifier
            .fillMaxWidth()
            .height(TIMELINE_H)
            .background(Palette.Timeline)
            .verticalScroll(vScroll)
    ) {
        Row(Modifier.fillMaxWidth().height(totalH)) {
            Column(Modifier.width(HEADER_W).height(totalH)) {
                Box(Modifier.width(HEADER_W).height(RULER_H))
                project.layers.forEachIndexed { index, layer ->
                    LayerHeader(
                        vm = vm,
                        layer = layer,
                        tint = Palette.LayerColors[index % Palette.LayerColors.size],
                        selected = layer.id == vm.selectedLayerId
                    )
                }
            }

            Box(
                Modifier
                    .weight(1f)
                    .height(totalH)
                    .horizontalScroll(hScroll)
            ) {
                Column(Modifier.width(contentW).height(totalH)) {
                    Ruler(totalMs = totalMs, width = contentW, onSeek = onSeek)
                    project.layers.forEachIndexed { index, layer ->
                        LayerLane(
                            vm = vm,
                            layer = layer,
                            tint = Palette.LayerColors[index % Palette.LayerColors.size],
                            width = contentW
                        )
                    }
                }
                Box(
                    Modifier
                        .offset(x = msToDp(vm.playhead))
                        .width(2.dp)
                        .height(totalH)
                        .background(Palette.Accent)
                )
            }
        }
    }
}

@Composable
private fun Ruler(totalMs: Long, width: Dp, onSeek: (Float) -> Unit) {
    Box(
        Modifier
            .width(width)
            .height(RULER_H)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onSeek(it.x) })
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { onSeek(it.x) },
                    onDrag = { change, _ ->
                        change.consume()
                        onSeek(change.position.x)
                    }
                )
            }
    ) {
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

@Composable
private fun LayerHeader(vm: AppViewModel, layer: Layer, tint: Color, selected: Boolean) {
    Column(
        Modifier
            .width(HEADER_W)
            .height(ROW_H)
            .background(if (selected) Palette.Card else Palette.Timeline)
            .clickable { vm.selectLayer(layer.id) }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ico(kind = iconFor(layer.type), tint = tint, size = 14.dp)
            Spacer(Modifier.width(6.dp))
            Txt(layer.name, size = 11, bold = true, maxLines = 1)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Ico(
                kind = if (layer.visible) IconKind.EYE else IconKind.EYE_OFF,
                tint = Palette.Muted,
                size = 16.dp,
                modifier = Modifier.clickable { vm.toggleLayerVisible(layer.id) }
            )
            Ico(
                kind = IconKind.UP,
                tint = Palette.Muted,
                size = 16.dp,
                modifier = Modifier.clickable { vm.moveLayer(layer.id, -1) }
            )
            Ico(
                kind = IconKind.DOWN,
                tint = Palette.Muted,
                size = 16.dp,
                modifier = Modifier.clickable { vm.moveLayer(layer.id, 1) }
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

@Composable
private fun LayerLane(vm: AppViewModel, layer: Layer, tint: Color, width: Dp) {
    Box(
        Modifier
            .width(width)
            .height(ROW_H)
            .clickable { vm.selectLayer(layer.id) }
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
