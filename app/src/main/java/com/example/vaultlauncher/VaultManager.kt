package com.example.vaultlauncher

import android.content.Context
import android.util.Base64
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class VaultManager(context: Context) {

    private val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)

    fun hasPin(): Boolean = prefs.contains(KEY_HASH)

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs.edit()
            .putString(KEY_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_HASH, Base64.encodeToString(hash(pin, salt), Base64.NO_WRAP))
            .apply()
    }

    fun verifyPin(pin: String): Boolean {
        val salt = Base64.decode(prefs.getString(KEY_SALT, null) ?: return false, Base64.NO_WRAP)
        val expected = Base64.decode(prefs.getString(KEY_HASH, null) ?: return false, Base64.NO_WRAP)
        return hash(pin, salt).contentEquals(expected)
    }

    fun hiddenPackages(): Set<String> =
        HashSet(prefs.getStringSet(KEY_APPS, emptySet()) ?: emptySet())

    fun add(pkg: String) = saveApps(hiddenPackages() + pkg)

    fun remove(pkg: String) = saveApps(hiddenPackages() - pkg)

    private fun saveApps(set: Set<String>) {
        prefs.edit().putStringSet(KEY_APPS, HashSet(set)).apply()
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private companion object {
        const val KEY_SALT = "salt"
        const val KEY_HASH = "hash"
        const val KEY_APPS = "apps"
        const val ITERATIONS = 100_000
    }
}
