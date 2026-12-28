package io.github.jeroenzzx.fotoslide

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import io.github.jeroenzzx.fotoslide.net.CredentialStore
import io.github.jeroenzzx.fotoslide.net.NextcloudClient
import io.github.jeroenzzx.fotoslide.net.VideoStillFetcher
import io.github.jeroenzzx.fotoslide.net.VideoStillKeyer

class FotoSlideApp : Application(), SingletonImageLoader.Factory {
    val client = NextcloudClient()
    val credentials by lazy { CredentialStore(this) }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { client.callFactory(credentials::load) }))
            add(VideoStillKeyer())
            add(VideoStillFetcher.Factory { client.callFactory(credentials::load) })
            add(VideoFrameDecoder.Factory())
        }
        .crossfade(true)
        .build()
}
