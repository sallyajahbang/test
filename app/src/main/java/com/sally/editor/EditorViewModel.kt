package com.sally.editor

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class EditorViewModel(app: Application) : AndroidViewModel(app) {

    private val timeline = Timeline()

    var videoUri by mutableStateOf<Uri?>(null)
        private set
    var clipCount by mutableIntStateOf(0)
        private set
    var totalMs by mutableLongStateOf(0L)
        private set
    var brightness by mutableFloatStateOf(0f)
    var contrast by mutableFloatStateOf(1f)
    var preview by mutableStateOf<Bitmap?>(null)
        private set

    fun addVideo(uri: Uri) {
        videoUri = uri
        viewModelScope.launch {
            val ms = withContext(Dispatchers.IO) { durationOf(uri) }
            timeline.addClip(ms)
            refresh()
        }
    }

    fun split(positionMs: Long) {
        if (timeline.splitAt(positionMs)) refresh()
    }

    fun removeClip(index: Int) {
        timeline.removeClip(index)
        refresh()
    }

    fun renderPreview(positionMs: Long) {
        val uri = videoUri ?: return
        val b = brightness
        val c = contrast
        viewModelScope.launch {
            preview = withContext(Dispatchers.Default) { framePreview(uri, positionMs, b, c) }
        }
    }

    private fun durationOf(uri: Uri): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(getApplication(), uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            r.release()
        }
    }

    private fun framePreview(uri: Uri, positionMs: Long, b: Float, c: Float): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(getApplication(), uri)
            val frame = r.getFrameAtTime(
                positionMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            ) ?: return null
            frame.copy(Bitmap.Config.ARGB_8888, true).also {
                NativeEngine.applyAdjustments(it, b, c)
            }
        } finally {
            r.release()
        }
    }

    private fun refresh() {
        clipCount = timeline.count
        totalMs = timeline.totalMs
    }

    override fun onCleared() {
        timeline.close()
    }
}
