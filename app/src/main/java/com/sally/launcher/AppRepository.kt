package com.sally.launcher

import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AppItem(
    val label: String,
    val componentName: ComponentName,
    val bitmap: ImageBitmap
)

/**
 * Cache daftar app di memori. Hidup selama proses launcher hidup,
 * sehingga kembali dari app lain tidak perlu memuat ulang.
 */
object AppCache {
    private val _apps = MutableStateFlow<List<AppItem>>(emptyList())
    val apps: StateFlow<List<AppItem>> = _apps.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var started = false

    fun start(context: Context) {
        if (started) return
        started = true

        val app = context.applicationContext
        refresh(app)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(
            app,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    refresh(context.applicationContext)
                }
            },
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
    }

    fun refresh(context: Context) {
        scope.launch { _apps.value = loadApps(context) }
    }

    private fun loadApps(context: Context): List<AppItem> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        return pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map { ri ->
                AppItem(
                    label = ri.loadLabel(pm).toString(),
                    componentName = ComponentName(ri.activityInfo.packageName, ri.activityInfo.name),
                    // Ikon langsung dikonversi ke bitmap kecil agar tidak perlu dihitung ulang saat scroll
                    bitmap = ri.loadIcon(pm).toBitmap(128, 128).asImageBitmap()
                )
            }
            .sortedBy { it.label.lowercase() }
    }
}

object AppRepository {

    fun launchWithZoom(context: Context, view: View, app: AppItem, bounds: Rect) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(app.componentName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val options = ActivityOptions.makeScaleUpAnimation(
            view,
            bounds.left.toInt(),
            bounds.top.toInt(),
            bounds.width.toInt(),
            bounds.height.toInt()
        )
        context.startActivity(intent, options.toBundle())
    }
}
