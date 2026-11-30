package com.sally.gallery

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.sally.gallery.net.Network

/**
 * Cache gambar global untuk Coil.
 * Memory cache 25% heap, disk cache 256 MB. Thumbnail yang sudah dibuka tidak diunduh ulang.
 */
class GalleryApp : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            // Gambar ikut lewat client yang sama, jadi DNS-over-HTTPS berlaku juga untuk thumbnail.
            .callFactory(Network.client)
            // Hardware bitmap tidak bisa digambar ke software canvas, dan snapshot blur memakai itu.
            .allowHardware(false)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
