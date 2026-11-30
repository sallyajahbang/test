package com.sally.editor

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun HomeScreen(vm: AppViewModel, onOpen: (String) -> Unit) {
    var showCreate by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Project?>(null) }
    val backdrop = LocalBlurBackdrop.current

    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(Modifier.fillMaxSize()) {
            Txt(
                "Proyek",
                size = 28,
                bold = true,
                modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 12.dp)
            )
            if (vm.projects.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Txt("Belum ada proyek", size = 14, color = Palette.Muted)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 96.dp)
                ) {
                    items(vm.projects, key = { it.id }) { p ->
                        ProjectRow(
                            p = p,
                            onOpen = { onOpen(p.id) },
                            onRename = { backdrop.present { renaming = p } }
                        )
                    }
                }
            }
        }

        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
                .size(58.dp)
                .clip(CircleShape)
                .background(Palette.Accent)
                .clickable { backdrop.present { showCreate = true } },
            contentAlignment = Alignment.Center
        ) {
            Ico(kind = IconKind.ADD, tint = Palette.Bg, size = 26.dp)
        }
    }

    if (showCreate) {
        CreateProjectDialog(
            onDismiss = { showCreate = false },
            onCreate = { title, aspect, fps -> vm.createProject(title, aspect, fps) }
        )
    }

    renaming?.let { p ->
        RenameDialog(
            initial = p.title,
            onDismiss = { renaming = null },
            onSave = { vm.renameProject(p.id, it) }
        )
    }
}

@Composable
fun ProjectRow(p: Project, onOpen: () -> Unit, onRename: () -> Unit) {
    val ctx = LocalContext.current
    // Thumbnail dibaca ulang saat proyek disimpan (updatedAt berubah)
    val thumb = remember(p.id, p.updatedAt) {
        val f = ProjectStore.thumbFile(ctx, p.id)
        if (f.exists()) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
    }

    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(10.dp))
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
                    Txt(p.aspect.label, size = 12, bold = true, color = Palette.Muted)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Txt(p.title, size = 16, bold = true, maxLines = 1)
                Spacer(Modifier.height(4.dp))
                Txt(
                    "${p.fps} fps • ${p.layers.size} layer • ${formatTime(p.durationMs)}",
                    size = 12,
                    color = Palette.Muted
                )
            }
            Ico(
                kind = IconKind.PENCIL,
                tint = Palette.Muted,
                size = 20.dp,
                modifier = Modifier.clickable(onClick = onRename).padding(8.dp)
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(start = 98.dp)
                .height(1.dp)
                .background(Palette.Stroke)
        )
    }
}

@Composable
fun CreateProjectDialog(onDismiss: () -> Unit, onCreate: (String, AspectRatio, Int) -> Unit) {
    var title by remember { mutableStateOf("") }
    var aspect by remember { mutableStateOf(AspectRatio.LANDSCAPE_16_9) }
    var fps by remember { mutableIntStateOf(30) }

    BlurDialog(onDismissRequest = onDismiss) {
        DialogCard {
            Txt("Proyek baru", size = 20, bold = true)
            Spacer(Modifier.height(16.dp))
            Txt("Judul", size = 12, color = Palette.Muted)
            Spacer(Modifier.height(6.dp))
            TextInput(value = title, onValueChange = { title = it }, hint = "Nama proyek")
            Spacer(Modifier.height(16.dp))
            Txt("Aspect ratio", size = 12, color = Palette.Muted)
            Spacer(Modifier.height(6.dp))
            ChipRow(
                options = AspectRatio.entries,
                selected = aspect,
                label = { it.label },
                onSelect = { aspect = it }
            )
            Spacer(Modifier.height(16.dp))
            Txt("Frame rate", size = 12, color = Palette.Muted)
            Spacer(Modifier.height(6.dp))
            ChipRow(
                options = FPS_OPTIONS,
                selected = fps,
                label = { "$it fps" },
                onSelect = { fps = it }
            )
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextAction("Batal") { onDismiss() }
                TextAction("Buat", primary = true) {
                    onCreate(title, aspect, fps)
                    onDismiss()
                }
            }
        }
    }
}

@Composable
fun RenameDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }

    BlurDialog(onDismissRequest = onDismiss) {
        DialogCard {
            Txt("Ubah nama proyek", size = 18, bold = true)
            Spacer(Modifier.height(14.dp))
            TextInput(value = text, onValueChange = { text = it }, hint = "Judul proyek")
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextAction("Batal") { onDismiss() }
                TextAction("Simpan", primary = true) {
                    onSave(text.ifBlank { initial })
                    onDismiss()
                }
            }
        }
    }
}
