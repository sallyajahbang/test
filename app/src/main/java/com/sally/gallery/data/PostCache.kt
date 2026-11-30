package com.sally.gallery.data

import java.util.concurrent.ConcurrentHashMap

/**
 * Cache post yang sudah pernah tampil di Beranda/Cari.
 * Dipakai layar Lihat supaya tidak perlu request ulang.
 */
object PostCache {
    private val posts = ConcurrentHashMap<Long, Post>()

    fun putAll(list: List<Post>) {
        list.forEach { posts[it.id] = it }
    }

    fun get(id: Long): Post? = posts[id]
}
