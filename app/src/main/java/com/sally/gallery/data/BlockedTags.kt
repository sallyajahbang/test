package com.sally.gallery.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf

/**
 * Daftar tag yang disembunyikan dari Home dan rekomendasi.
 * Disimpan di SharedPreferences supaya tetap ada setelah app ditutup.
 * Penyaringan dilakukan di aplikasi, bukan lewat tag negatif di server,
 * jadi tidak memakai slot tag pencarian (akun gratis dibatasi jumlah tag).
 */
object BlockedTags {
    private const val PREFS = "sally_prefs"
    private const val KEY = "blocked_tags"

    private var prefs: SharedPreferences? = null
    private val state = mutableStateOf<Set<String>>(emptySet())

    /** Tag yang diblokir. Membaca ini di composable membuat UI ikut berubah. */
    val tags: Set<String>
        get() = state.value

    /** Dipanggil sekali dari Application.onCreate. */
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        state.value = p.getStringSet(KEY, null)?.toSet().orEmpty()
    }

    /** Menambah tag. Mengembalikan false kalau hasilnya kosong atau sudah ada. */
    fun add(raw: String): Boolean {
        val tag = normalize(raw)
        if (tag.isEmpty() || tag in state.value) return false
        state.value = state.value + tag
        save()
        return true
    }

    fun remove(tag: String) {
        if (tag !in state.value) return
        state.value = state.value - tag
        save()
    }

    /** Post disembunyikan kalau salah satu tag-nya ada di daftar. */
    fun isBlocked(post: Post): Boolean = post.tags.any { it in state.value }

    /** Tag di booru memakai garis bawah dan huruf kecil, jadi input disesuaikan dengan itu. */
    fun normalize(raw: String): String = raw.trim().lowercase().replace(' ', '_')

    private fun save() {
        prefs?.edit()?.putStringSet(KEY, state.value)?.apply()
    }
}
