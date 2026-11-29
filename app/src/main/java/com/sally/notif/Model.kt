package com.sally.notif

import android.app.PendingIntent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import java.util.concurrent.CopyOnWriteArrayList

/** Tombol aksi yang dibawa notifikasi (Balas, Arsipkan, dll.). */
data class ActionItem(
    val label: String,
    val intent: PendingIntent?
)

/** Semua isi notifikasi yang ditampilkan Sally. */
data class NotifEntry(
    val key: String,
    val pkg: String,
    val appLabel: String,
    val icon: Drawable?,
    val title: String,
    val bigTitle: String,
    val text: String,
    val bigText: String,
    val subText: String,
    val infoText: String,
    val summaryText: String,
    val lines: List<String>,
    val picture: Bitmap?,
    val actions: List<ActionItem>,
    val time: Long,
    val contentIntent: PendingIntent?
)

/** Daftar notifikasi aktif di memori. Diakses dari main thread saja. */
object NotifStore {

    private const val MAX = 100

    private val items = ArrayDeque<NotifEntry>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun all(): List<NotifEntry> = items.toList()

    fun add(entry: NotifEntry) {
        items.removeAll { it.key == entry.key }
        items.addFirst(entry)
        while (items.size > MAX) items.removeLast()
        changed()
    }

    fun remove(key: String) {
        if (items.removeAll { it.key == key }) changed()
    }

    fun clear() {
        if (items.isNotEmpty()) {
            items.clear()
            changed()
        }
    }

    fun addListener(l: () -> Unit) {
        listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    private fun changed() {
        listeners.forEach { it() }
    }
}
