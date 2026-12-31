package dev.mome.nativeapp

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory

/** Configures persistent Coil disk/memory caching and warms shared HTTP sockets on app launch. */
class MomeApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        MomeFastCache.init(this)
    }

    override fun newImageLoader(): ImageLoader = MomeFastCache.createImageLoader(this)
}
