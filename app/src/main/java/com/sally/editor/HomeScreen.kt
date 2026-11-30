package com.sally.editor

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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

@Composable
fun HomeScreen(vm: AppViewModel, onOpen: (String) -> Unit) {
    var showCreate by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Project?>(null) }

    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(12.dp))
            Txt("Sally", size = 34, bold = true, color = Palette.Accent)
            Txt("Proyek kamu", size = 14, color = Palette.Muted)
            Spacer(Modifier.height(18.dp))
            if (vm.projects.isEmpty()) {
                Txt("Belum ada proyek. Tekan + Proyek untuk mulai.", size = 14, color = Palette.Muted)
            }
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 90.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(vm.projects, key = { it.id }) { p ->
                    ProjectCard(
                        p = p,
                        onOpen = { onOpen(p.id) },
                        onRename = { renaming = p }
                    )
                }
            }
        }

        SallyButton(
            "+ Proyek",
            primary = true,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp)
        ) { showCreate = true }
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
fun ProjectCard(p: Project, onOpen: () -> Unit, onRename: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.Card)
            .clickable(onClick = onOpen)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(58.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Palette.Panel),
            contentAlignment = Alignment.Center
        ) {
            Txt(p.aspect.label, size = 12, bold = true, color = Palette.Accent)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(p.title, size = 17, bold = true, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            Txt(
                "${p.fps} fps • ${p.layers.size} layer • ${formatTime(p.durationMs)}",
                size = 12,
                color = Palette.Muted
            )
        }
        Txt(
            "Ubah nama",
            size = 12,
            color = Palette.Accent,
            modifier = Modifier.clickable(onClick = onRename).padding(8.dp)
        )
    }
}

@Composable
fun CreateProjectDialog(onDismiss: () -> Unit, onCreate: (String, AspectRatio, Int) -> Unit) {
    var title by remember { mutableStateOf("") }
    var aspect by remember { mutableStateOf(AspectRatio.LANDSCAPE_16_9) }
    var fps by remember { mutableIntStateOf(30) }

    Dialog(onDismissRequest = onDismiss) {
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
                SallyButton("Batal") { onDismiss() }
                Spacer(Modifier.width(10.dp))
                SallyButton("Buat", primary = true) {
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

    Dialog(onDismissRequest = onDismiss) {
        DialogCard {
            Txt("Ubah nama proyek", size = 18, bold = true)
            Spacer(Modifier.height(14.dp))
            TextInput(value = text, onValueChange = { text = it }, hint = "Judul proyek")
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                SallyButton("Batal") { onDismiss() }
                Spacer(Modifier.width(10.dp))
                SallyButton("Simpan", primary = true) {
                    onSave(text.ifBlank { initial })
                    onDismiss()
                }
            }
        }
    }
}
