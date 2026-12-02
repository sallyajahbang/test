package com.sally.gallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.sally.gallery.data.DownloadItem
import com.sally.gallery.data.DownloadManager
import com.sally.gallery.data.DownloadStatus
import com.sally.gallery.data.formatBytes
import com.sally.gallery.kit.Glyph
import com.sally.gallery.kit.Kit
import com.sally.gallery.kit.KitGhostButton
import com.sally.gallery.kit.KitIconButton
import com.sally.gallery.kit.KitText

/** Daftar unduhan: progres, pause, lanjut, dan cancel. Tombol Media membuka layar lihat media. */
@Composable
fun DownloadsScreen(onBack: () -> Unit, onOpenLibrary: () -> Unit) {
    val downloads by DownloadManager.items.collectAsState()
    BackHandler { onBack() }

    Column(
        Modifier
            .fillMaxSize()
            .background(Kit.colors.background)
            .statusBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KitIconButton(Glyph.BACK, onClick = onBack)
            Spacer(Modifier.width(10.dp))
            KitText("Downloads", Kit.type.title, Kit.colors.text, Modifier.weight(1f))
            KitGhostButton("Media", onOpenLibrary)
            if (downloads.any { it.isFinished }) {
                Spacer(Modifier.width(8.dp))
                KitGhostButton("Clear finished", { DownloadManager.clearFinished() })
            }
        }

        if (downloads.isEmpty()) {
            KitText("No downloads yet", Kit.type.body, Kit.colors.textMuted, Modifier.padding(16.dp))
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(downloads, key = { it.postId }) { item ->
                    DownloadRow(item)
                }
            }
        }
    }
}

@Composable
private fun DownloadRow(item: DownloadItem) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Kit.radius))
            .background(Kit.colors.surface)
            .padding(12.dp),
    ) {
        KitText(item.fileName, Kit.type.body, Kit.colors.text, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        val statusColor = when (item.status) {
            DownloadStatus.FAILED -> Kit.colors.danger
            DownloadStatus.DONE -> Kit.colors.accent
            else -> Kit.colors.textMuted
        }
        KitText(statusText(item), Kit.type.caption, statusColor)

        if (!item.isFinished) {
            Spacer(Modifier.height(8.dp))
            ProgressBar(item.fraction)
        }

        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            when (item.status) {
                DownloadStatus.QUEUED, DownloadStatus.RUNNING -> {
                    KitIconButton(Glyph.PAUSE, onClick = { DownloadManager.pause(item.postId) })
                    Spacer(Modifier.width(8.dp))
                    KitIconButton(Glyph.CLOSE, onClick = { DownloadManager.cancel(item.postId) })
                }
                DownloadStatus.PAUSED, DownloadStatus.FAILED -> {
                    KitIconButton(Glyph.PLAY, onClick = { DownloadManager.resume(item.postId) })
                    Spacer(Modifier.width(8.dp))
                    KitIconButton(Glyph.CLOSE, onClick = { DownloadManager.cancel(item.postId) })
                }
                DownloadStatus.DONE, DownloadStatus.CANCELLED -> {
                    KitIconButton(Glyph.CLOSE, onClick = { DownloadManager.remove(item.postId) })
                }
            }
        }
    }
}

@Composable
private fun ProgressBar(fraction: Float?) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(CircleShape)
            .background(Kit.colors.surfaceHigh),
    ) {
        if (fraction != null) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Kit.colors.accent),
            )
        }
    }
}

private fun statusText(item: DownloadItem): String = when (item.status) {
    DownloadStatus.QUEUED -> "Queued"
    DownloadStatus.RUNNING -> {
        val percent = item.fraction?.let { "${(it * 100).toInt()}%  •  " }.orEmpty()
        "Downloading  •  $percent${formatBytes(item.bytesDone)}"
    }
    DownloadStatus.PAUSED -> "Paused  •  ${formatBytes(item.bytesDone)}"
    DownloadStatus.DONE -> "Saved to ${item.location}"
    DownloadStatus.FAILED -> "Failed: ${item.error}"
    DownloadStatus.CANCELLED -> "Cancelled"
}
