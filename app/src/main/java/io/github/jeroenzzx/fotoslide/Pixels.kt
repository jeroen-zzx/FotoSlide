package io.github.jeroenzzx.fotoslide

import android.content.Context
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.toBitmap

/** A small picture as ARGB, to work with. */
class Pixels(val argb: IntArray, val width: Int, val height: Int) {
    companion object {
        /** [preview] in a box of [size], or null when there is no picture of it. */
        suspend fun of(context: Context, preview: Any?, size: Int): Pixels? {
            // Not in the memory cache, where they would push out what is on the screen.
            val request = ImageRequest.Builder(context).data(preview ?: return null).size(size).precision(Precision.INEXACT)
                .allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).build()
            val bitmap = SingletonImageLoader.get(context).execute(request).image?.toBitmap() ?: return null
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            return Pixels(pixels, bitmap.width, bitmap.height)
        }
    }
}
