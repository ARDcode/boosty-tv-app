package ru.ardcode.boostytv

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class BoostyTvApplication : Application(), ImageLoaderFactory {

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.2).build() }
        .diskCache {
            DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(150L * 1024 * 1024).build()
        }
        // An address changes with its picture (change_time), so a stored file
        // never needs to be checked again.
        .respectCacheHeaders(false)
        // Half the memory per picture on boxes without hardware bitmaps.
        .allowRgb565(true)
        .crossfade(150)
        .build()
}
