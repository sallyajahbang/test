package com.example.vaultlauncher

import android.content.Intent
import android.content.pm.PackageManager

object AppRepository {

    /** Dipanggil dari background thread; ikon ikut diambil di sini supaya scroll tidak tersendat. */
    fun load(pm: PackageManager, ownPackage: String): List<AppEntry> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .asSequence()
            .filter { it.activityInfo.packageName != ownPackage }
            .distinctBy { it.activityInfo.packageName }
            .map { ri ->
                AppEntry(
                    label = ri.loadLabel(pm).toString(),
                    packageName = ri.activityInfo.packageName,
                    icon = ri.loadIcon(pm)
                )
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }
}
