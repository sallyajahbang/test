package com.sally.notif

import android.app.PendingIntent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable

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
