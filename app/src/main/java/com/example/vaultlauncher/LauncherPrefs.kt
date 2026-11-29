package com.example.vaultlauncher

import android.content.Context

class LauncherPrefs(context: Context) {

    private val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    /** Package yang ditampilkan di beranda, sesuai urutan penambahan. */
    fun pinned(): List<String> =
        prefs.getString(KEY_PINNED, "").orEmpty().split(',').filter { it.isNotEmpty() }

    fun togglePin(pkg: String) {
        val list = pinned().toMutableList()
        if (!list.remove(pkg)) list.add(pkg)
        prefs.edit().putString(KEY_PINNED, list.joinToString(",")).apply()
    }

    var useCustomWallpaper: Boolean
        get() = prefs.getBoolean(KEY_CUSTOM_WP, false)
        set(value) { prefs.edit().putBoolean(KEY_CUSTOM_WP, value).apply() }

    private companion object {
        const val KEY_PINNED = "pinned"
        const val KEY_CUSTOM_WP = "custom_wp"
    }
}
