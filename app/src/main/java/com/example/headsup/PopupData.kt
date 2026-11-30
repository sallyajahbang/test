package com.example.headsup

import android.app.PendingIntent
import android.app.RemoteInput
import android.graphics.Bitmap
import android.graphics.drawable.Drawable

/** Satu tombol aksi dari notifikasi asli (misalnya Balas, Tandai dibaca, Arsip). */
class ActionItem(
    val title: CharSequence,
    val intent: PendingIntent,
    val remoteInputs: Array<RemoteInput>?
)

/** Semua komponen yang dibaca dari sebuah notifikasi. */
class PopupData(
    val packageName: String?,
    val appName: String,
    val appIcon: Drawable?,
    val channelId: String?,
    val postTime: Long,
    val title: String,
    val body: String,
    val bigText: String?,
    val subText: String?,
    val infoText: String?,
    val messages: List<String>,
    val largeIcon: Drawable?,
    val picture: Bitmap?,
    val progress: Int?,
    val progressMax: Int?,
    val contentIntent: PendingIntent?,
    val actions: List<ActionItem>
)
