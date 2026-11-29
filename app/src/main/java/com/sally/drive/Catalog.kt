package com.sally.drive

import android.content.Context
import org.json.JSONArray
import java.io.File

/** Daftar berkas yang disimpan di perangkat (catalog.json). */
object Catalog {
    private var file: File? = null
    private val items = mutableListOf<Entry>()

    @Synchronized
    fun init(ctx: Context) {
        if (file != null) return
        val f = File(ctx.filesDir, "catalog.json")
        file = f
        if (f.exists()) {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) items += Entry.fromJson(arr.getJSONObject(i))
        }
    }

    @Synchronized
    fun all(): List<Entry> = items.sortedByDescending { it.createdAt }

    @Synchronized
    fun add(e: Entry) {
        items += e
        save()
    }

    @Synchronized
    fun remove(id: String) {
        items.removeAll { it.id == id }
        save()
    }

    private fun save() {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        file?.writeText(arr.toString())
    }
}
