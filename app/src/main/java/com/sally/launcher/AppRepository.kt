package com.sally.launcher

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.view.View
import androidx.compose.ui.geometry.Rect

data class AppItem(
    val label: String,
    val componentName: ComponentName,
    val icon: Drawable
)

object AppRepository {

    fun loadApps(context: Context): List<AppItem> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        return pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map { ri ->
                AppItem(
                    label = ri.loadLabel(pm).toString(),
                    componentName = ComponentName(ri.activityInfo.packageName, ri.activityInfo.name),
                    icon = ri.loadIcon(pm)
                )
            }
            .sortedBy { it.label.lowercase() }
    }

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
