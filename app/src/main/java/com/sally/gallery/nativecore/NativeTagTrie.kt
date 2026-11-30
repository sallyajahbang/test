package com.sally.gallery.nativecore

/**
 * Pembungkus C++ TagTrie (lihat app/src/main/cpp/trie.cpp).
 * Dipakai untuk autocomplete offline dari tag yang sudah pernah dilihat.
 * Harus di-close() saat tidak dipakai lagi.
 */
class NativeTagTrie : AutoCloseable {

    private var handle: Long = nativeCreate()

    fun insert(word: String, weight: Int = 1) {
        if (handle != 0L && word.isNotBlank()) nativeInsert(handle, word.lowercase(), weight)
    }

    fun suggest(prefix: String, limit: Int = 10): List<String> {
        if (handle == 0L || prefix.isBlank()) return emptyList()
        return nativeSuggest(handle, prefix.lowercase(), limit).toList()
    }

    override fun close() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }

    private external fun nativeCreate(): Long
    private external fun nativeInsert(handle: Long, word: String, weight: Int)
    private external fun nativeSuggest(handle: Long, prefix: String, limit: Int): Array<String>
    private external fun nativeDestroy(handle: Long)

    companion object {
        init {
            System.loadLibrary("sallynative")
        }
    }
}
