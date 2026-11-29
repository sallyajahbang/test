package com.sally.drive

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Token bot dan ID grup disimpan terenkripsi. */
object Prefs {
    private fun prefs(ctx: Context): SharedPreferences {
        val key = MasterKey.Builder(ctx)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            ctx,
            "sally_drive_secure",
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun save(ctx: Context, token: String, chatId: String) {
        prefs(ctx).edit().putString("token", token).putString("chat", chatId).apply()
    }

    fun token(ctx: Context): String? = prefs(ctx).getString("token", null)
    fun chatId(ctx: Context): String? = prefs(ctx).getString("chat", null)

    fun clear(ctx: Context) {
        prefs(ctx).edit().clear().apply()
    }
}
