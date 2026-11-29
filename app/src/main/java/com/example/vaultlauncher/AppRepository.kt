package com.example.vaultlauncher

import android.content.Intent
import android.content.pm.PackageManager

object AppRepository {

    fun loadLaunchableApps(pm: PackageManager, ownPackage: String): List<AppEntry> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.packageName != ownPackage }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }
}
