package com.sally.editor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.spacedBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class MainActivity : ComponentActivity() {
    private val vm: EditorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SallyTheme { EditorScreen(vm) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(vm: EditorViewModel) {
    val context = LocalContext.current
    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(Unit) { onDispose { player.release() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            vm.addVideo(uri)
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
        }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Sally") }) }) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(onClick = { picker.launch("video/*") }, modifier = Modifier.fillMaxWidth()) {
                Text("Pilih video")
            }

            AndroidView(
                factory = { ctx -> PlayerView(ctx).also { it.player = player } },
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.split(player.currentPosition) },
                    enabled = vm.videoUri != null
                ) { Text("Potong di posisi") }

                OutlinedButton(
                    onClick = { vm.renderPreview(player.currentPosition) },
                    enabled = vm.videoUri != null
                ) { Text("Preview filter") }
            }

            Text(
                "Timeline: ${vm.clipCount} klip • ${vm.totalMs / 1000} detik",
                style = MaterialTheme.typography.titleMedium
            )

            repeat(vm.clipCount) { i ->
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Klip ${i + 1}", modifier = Modifier.padding(end = 8.dp))
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { vm.removeClip(i) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Hapus klip")
                        }
                    }
                }
            }

            Text("Brightness: ${"%.2f".format(vm.brightness)}")
            Slider(
                value = vm.brightness,
                onValueChange = { vm.brightness = it },
                valueRange = -0.5f..0.5f
            )

            Text("Contrast: ${"%.2f".format(vm.contrast)}")
            Slider(
                value = vm.contrast,
                onValueChange = { vm.contrast = it },
                valueRange = 0.5f..2f
            )

            vm.preview?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Preview filter",
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
