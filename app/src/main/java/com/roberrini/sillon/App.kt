package com.roberrini.sillon

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.roberrini.sillon.data.Db
import com.roberrini.sillon.library.ArtStore
import com.roberrini.sillon.library.Downloads
import com.roberrini.sillon.library.Explore
import com.roberrini.sillon.library.Library
import com.roberrini.sillon.library.Scanner
import com.roberrini.sillon.net.Http
import com.roberrini.sillon.net.NtsAccount
import com.roberrini.sillon.net.StreamResolver
import com.roberrini.sillon.playback.QueueStore
import com.roberrini.sillon.playback.Recents
import com.roberrini.sillon.playback.StationBook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Holds the few things that live as long as the process. */
class App : Application(), SingletonImageLoader.Factory {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val dao by lazy { Db.open(this).library() }
    val art by lazy { ArtStore(this) }
    val scanner by lazy { Scanner(this, dao, art) }
    val library by lazy { Library(this, dao, art, scanner, scope, nts, queueStore) }
    val nts by lazy { NtsAccount(this, scope) }
    val resolver by lazy { StreamResolver(dao) }
    val downloads by lazy { Downloads(this) }
    val stations by lazy { StationBook(dao, scope) }
    val queueStore by lazy { QueueStore(this) }
    val explore by lazy { Explore() }
    val recents by lazy { Recents(this, queueStore) }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.client })) }
        .crossfade(250)
        .build()

    companion object {
        lateinit var instance: App
            private set
    }
}
