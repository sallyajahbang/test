package com.sally.gallery.ui

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.sally.gallery.data.Downloader
import com.sally.gallery.kit.Glyph
import com.sally.gallery.kit.Kit
import com.sally.gallery.kit.KitGlyph
import com.sally.gallery.kit.KitIconButton
import com.sally.gallery.kit.KitSpinner
import com.sally.gallery.kit.KitText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Satu file hasil download yang tersimpan di penyimpanan. */
data class LocalMedia(
    val name: String,
    val uri: Uri,
    val isVideo: Boolean,
    val dateAdded: Long,
)

private val VIDEO_EXTENSIONS = setOf("mp4", "webm", "mkv", "mov")

/**
 * Membaca daftar file hasil download. Dipanggil di thread IO.
 * - Android 10 ke atas: gambar dan video dari koleksi Images dan Video (folder galeri),
 *   ditambah hasil lama di folder Download. Semua lewat MediaStore, jadi tetap ada setelah app ditutup.
 * - Android 8 dan 9: membaca folder publik Pictures dan Movies, ditambah folder khusus app.
 */
fun loadLocalMedia(context: Context): List<LocalMedia> {
    val found = mutableListOf<LocalMedia>()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        found += queryCollection(
            context,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            "${Environment.DIRECTORY_PICTURES}/${Downloader.FOLDER}%",
            forcedVideo = false,
        )
        found += queryCollection(
            context,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            "${Environment.DIRECTORY_MOVIES}/${Downloader.FOLDER}%",
            forcedVideo = true,
        )
        found += queryCollection(
            context,
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            "${Environment.DIRECTORY_DOWNLOADS}/${Downloader.FOLDER}%",
            forcedVideo = null,
        )
    } else {
        found += listFolder(publicFolder(Environment.DIRECTORY_PICTURES), forcedVideo = false)
        found += listFolder(publicFolder(Environment.DIRECTORY_MOVIES), forcedVideo = true)
        val appFolder = File(
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
            Downloader.FOLDER,
        )
        found += listFolder(appFolder, forcedVideo = null)
    }
    return found.sortedByDescending { it.dateAdded }
}

/**
 * Mengambil file dari satu koleksi MediaStore yang berada di folder [relativePath].
 * [forcedVideo] null berarti jenis file ditentukan dari MIME type.
 */
private fun queryCollection(
    context: Context,
    collection: Uri,
    relativePath: String,
    forcedVideo: Boolean?,
): List<LocalMedia> {
    val result = mutableListOf<LocalMedia>()
    val projection = arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.MIME_TYPE,
        MediaStore.MediaColumns.DATE_ADDED,
    )
    val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
    context.contentResolver.query(collection, projection, selection, arrayOf(relativePath), null)
        ?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            while (cursor.moveToNext()) {
                val uri = ContentUris.withAppendedId(collection, cursor.getLong(idCol))
                result += LocalMedia(
                    name = cursor.getString(nameCol).orEmpty(),
                    uri = uri,
                    isVideo = forcedVideo ?: cursor.getString(mimeCol).orEmpty().startsWith("video/"),
                    dateAdded = cursor.getLong(dateCol),
                )
            }
        }
    return result
}

@Suppress("DEPRECATION")
private fun publicFolder(type: String): File =
    File(Environment.getExternalStoragePublicDirectory(type), Downloader.FOLDER)

/** Daftar file di sebuah folder (Android 8 dan 9). */
private fun listFolder(dir: File, forcedVideo: Boolean?): List<LocalMedia> =
    dir.listFiles().orEmpty()
        .filter { it.isFile }
        .map { file ->
            LocalMedia(
                name = file.name,
                uri = Uri.fromFile(file),
                isVideo = forcedVideo ?: (file.extension.lowercase() in VIDEO_EXTENSIONS),
                dateAdded = file.lastModified() / 1000,
            )
        }

/** Layar lihat media: grid gambar dan video hasil download. Ketuk untuk membuka. */
@Composable
fun LibraryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val media by produceState<List<LocalMedia>?>(initialValue = null) {
        value = withContext(Dispatchers.IO) { loadLocalMedia(context) }
    }
    var opened by remember { mutableStateOf<LocalMedia?>(null) }

    BackHandler {
        if (opened != null) opened = null else onBack()
    }

    Box(Modifier.fillMaxSize().background(Kit.colors.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KitIconButton(Glyph.BACK, onClick = onBack)
                Spacer(Modifier.width(10.dp))
                KitText("Media", Kit.type.title, Kit.colors.text)
            }

            val list = media
            when {
                list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    KitSpinner(Modifier.size(36.dp))
                }
                list.isEmpty() -> KitText(
                    "No media",
                    Kit.type.body,
                    Kit.colors.textMuted,
                    Modifier.padding(16.dp),
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(list, key = { it.uri.toString() }) { item ->
                        LibraryTile(item) { opened = item }
                    }
                }
            }
        }

        opened?.let { item ->
            MediaViewer(item = item, onClose = { opened = null })
        }
    }
}

@Composable
private fun LibraryTile(item: LocalMedia, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(Kit.colors.surface)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (item.isVideo) {
            KitGlyph(Glyph.VIDEO, Kit.colors.textMuted, Modifier.size(32.dp))
        } else {
            AsyncImage(
                model = item.uri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Tampilan penuh satu file. Video memakai pemutar yang sama dengan Lihat, termasuk fullscreen. */
@Composable
private fun MediaViewer(item: LocalMedia, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (item.isVideo) {
            GalleryVideoPlayer(url = item.uri.toString(), modifier = Modifier.fillMaxSize())
        } else {
            AsyncImage(
                model = item.uri,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
        KitIconButton(
            glyph = Glyph.BACK,
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(8.dp),
        )
    }
}
