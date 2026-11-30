package com.sally.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private val PX_PER_SEC = 90f
private val ROW_H = 64.dp
private val RULER_H = 28.dp
private val HEADER_W = 124.dp
private val TIMELINE_H = 230.dp

fun msToDp(ms: Long): Dp = (ms / 1000f * PX_PER_SEC).dp

@Composable
fun EditorScreen(vm: AppViewModel, project: Project) {
    val context = LocalContext.current
    val glView = remember { VideoGlView(context) { surface -> vm.attachSurface(surface) } }
    DisposableEffect(glView) {
        glView.onResume()
        onDispose { glView.onPause() }
    }

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.addMedia(uri)
    }

    var showRename by remember { mutableStateOf(false) }
    var showEffects by remember { mutableStateOf(false) }

    val live = vm.activeClip
    val selected = vm.selectedClip

    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.fillMaxSize()) {

            // Menu atas
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Txt(
                    "←",
                    size = 22,
                    modifier = Modifier.clickable { vm.closeProject() }.padding(horizontal = 10.dp, vertical = 4.dp)
                )
                Column(Modifier.weight(1f).clickable { showRename = true }) {
                    Txt(project.title, size = 16, bold = true, maxLines = 1)
                    Txt(
                        "${project.aspect.label} • ${project.fps} fps • ketuk judul untuk ubah nama",
                        size = 11,
                        color = Palette.Muted,
                        maxLines = 1
                    )
                }
                Txt(
                    "${formatTime(vm.playhead)} / ${formatTime(project.durationMs)}",
                    size = 12,
                    color = Palette.Muted
                )
            }

            // Preview realtime
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .aspectRatio(project.aspect.ratio)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black)
                ) {
                    AndroidView(
                        factory = { glView },
                        update = { view -> applyPreview(view, live) },
                        modifier = Modifier.fillMaxSize()
                    )
                    if (live == null) {
                        Txt(
                            "Tidak ada klip di playhead",
                            size = 13,
                            color = Palette.Muted,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                }
            }

            // Toolbar
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ToolButton(
                    if (vm.playing) "❚❚" else "▶",
                    if (vm.playing) "Jeda" else "Putar",
                    highlight = true
                ) { vm.togglePlay() }
                ToolButton("⏮", "Awal") { vm.seekTo(0L) }
                ToolButton("✂", "Potong") { vm.splitAtPlayhead() }
                ToolButton("⧉", "Duplikat", enabled = selected != null) { vm.duplicateSelected() }
                ToolButton("⌫", "Hapus", enabled = selected != null) { vm.deleteSelected() }
                ToolButton("fx", "Efek", enabled = selected != null) { showEffects = true }
                ToolButton("+", "Media") { pickMedia.launch("video/*") }
                ToolButton("≡", "Layer baru") { vm.addLayer() }
            }

            // Timeline per layer
            TimelinePanel(vm = vm, project = project)
        }

        if (showEffects) {
            EffectsSheet(vm = vm, clip = selected, onClose = { showEffects = false })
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

private fun applyPreview(view: VideoGlView, clip: Clip?) {
    val r = view.renderer
    r.active = clip != null
    if (clip != null) {
        r.videoW = clip.width.toFloat()
        r.videoH = clip.height.toFloat()
    }
    r.params = effectArray(clip)
    view.requestRender()
}

@Composable
fun TimelinePanel(vm: AppViewModel, project: Project) {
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
            .background(Palette.Panel)
            .verticalScroll(vScroll)
    ) {
        Row(Modifier.fillMaxWidth().height(totalH)) {
            // Header layer (tetap di kiri)
            Column(Modifier.width(HEADER_W).height(totalH)) {
                Box(Modifier.width(HEADER_W).height(RULER_H).background(Palette.Bg))
                project.layers.forEach { layer ->
                    LayerHeader(vm = vm, layer = layer, selected = layer.id == vm.selectedLayerId)
                }
            }

            // Area yang bisa discroll horizontal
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
                // Playhead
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
fun Ruler(totalMs: Long, width: Dp, onSeek: (Float) -> Unit) {
    Box(
        Modifier
            .width(width)
            .height(RULER_H)
            .background(Palette.Bg)
            .pointerInput(Unit) {
                detectTapGestures { onSeek(it.x) }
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
        for (s in 0..(totalMs / 1000L).toInt()) {
            Txt(
                "${s}s",
                size = 10,
                color = Palette.Muted,
                modifier = Modifier.offset(x = msToDp(s * 1000L) + 3.dp, y = 6.dp)
            )
        }
    }
}

@Composable
fun LayerHeader(vm: AppViewModel, layer: Layer, selected: Boolean) {
    Column(
        Modifier
            .width(HEADER_W)
            .height(ROW_H)
            .background(if (selected) Palette.Card else Palette.Panel)
            .clickable { vm.selectLayer(layer.id) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Txt(layer.name, size = 12, bold = true, maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Txt(
                if (layer.visible) "◉" else "○",
                size = 14,
                modifier = Modifier.clickable { vm.toggleLayerVisible(layer.id) }
            )
            Txt("▲", size = 12, modifier = Modifier.clickable { vm.moveLayer(layer.id, -1) })
            Txt("▼", size = 12, modifier = Modifier.clickable { vm.moveLayer(layer.id, 1) })
            Txt(
                "✕",
                size = 12,
                color = Palette.Danger,
                modifier = Modifier.clickable { vm.deleteLayer(layer.id) }
            )
        }
    }
}

@Composable
fun LayerLane(vm: AppViewModel, layer: Layer, tint: Color, width: Dp) {
    Box(
        Modifier
            .width(width)
            .height(ROW_H)
            .background(if (layer.visible) Palette.Card else Palette.Bg)
            .clickable { vm.selectLayer(layer.id) }
    ) {
        layer.clips.forEach { c ->
            val isSelected = c.id == vm.selectedClipId
            Box(
                Modifier
                    .offset(x = msToDp(c.startMs), y = 6.dp)
                    .width(msToDp(c.durationMs))
                    .height(ROW_H - 12.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (layer.visible) tint else tint.copy(alpha = 0.3f))
                    .border(if (isSelected) 2.dp else 0.dp, Palette.Text, RoundedCornerShape(8.dp))
                    .clickable { vm.selectClip(c.id) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Txt(c.name, size = 11, bold = true, maxLines = 1, color = Palette.Bg)
            }
        }
    }
}

@Composable
fun EffectsSheet(vm: AppViewModel, clip: Clip?, onClose: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(onClick = onClose)
    ) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(Palette.Panel)
                .clickable(onClick = {})
                .padding(20.dp)
        ) {
            Txt("Efek", size = 18, bold = true)
            Spacer(Modifier.height(4.dp))

            if (clip == null) {
                Txt("Pilih klip di timeline dulu.", size = 14, color = Palette.Muted)
            } else {
                Txt(clip.name, size = 12, color = Palette.Muted, maxLines = 1)
                Spacer(Modifier.height(12.dp))

                for ((kind, value) in clip.effects) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(kind.label, size = 14, modifier = Modifier.weight(1f))
                        Txt("%.2f".format(value), size = 12, color = Palette.Muted)
                        Spacer(Modifier.width(12.dp))
                        Txt(
                            "✕",
                            size = 14,
                            color = Palette.Danger,
                            modifier = Modifier.clickable { vm.removeEffect(kind) }
                        )
                    }
                    ValueSlider(
                        value = value,
                        min = kind.min,
                        max = kind.max,
                        onChange = { vm.setEffect(kind, it) }
                    )
                    Spacer(Modifier.height(10.dp))
                }

                val available = EffectKind.entries.filter { it !in clip.effects }
                Txt("Tambah efek", size = 13, color = Palette.Muted)
                Spacer(Modifier.height(8.dp))
                if (available.isEmpty()) {
                    Txt("Semua efek sudah dipakai.", size = 12, color = Palette.Muted)
                } else {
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

            Spacer(Modifier.height(16.dp))
            SallyButton("Selesai", primary = true, modifier = Modifier.fillMaxWidth()) { onClose() }
        }
    }
}
