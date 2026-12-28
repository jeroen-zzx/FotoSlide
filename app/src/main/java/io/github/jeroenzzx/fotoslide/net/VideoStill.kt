package io.github.jeroenzzx.fotoslide.net

import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A picture of a video on the server: the server's own preview, or else the video's first frame. */
data class VideoStill(val fileId: String, val etag: String, val previewUrl: String, val videoUrl: String) {
    val cacheKey: String get() = "still:$fileId:$etag:$previewUrl"
}

class VideoStillKeyer : Keyer<VideoStill> {
    override fun key(data: VideoStill, options: Options): String = data.cacheKey
}

/**
 * Most servers make no previews of videos. The first frame then comes from the video itself, of
 * which only the parts that hold it are fetched. It is kept with the other previews.
 */
class VideoStillFetcher(
    private val still: VideoStill,
    private val options: Options,
    private val loader: ImageLoader,
    private val calls: Call.Factory,
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val cache = loader.diskCache
        cache?.openSnapshot(still.cacheKey)?.let { saved ->
            return SourceFetchResult(ImageSource(saved.data, cache.fileSystem, still.cacheKey, saved), null, DataSource.DISK)
        }
        val image = serverPreview() ?: firstFrame()
        cache?.openEditor(still.cacheKey)?.let { editor ->
            try {
                cache.fileSystem.write(editor.data) { write(image) }
                editor.commit()
            } catch (_: IOException) {
                editor.abort() // Only a shortcut for next time.
            }
        }
        return SourceFetchResult(ImageSource(Buffer().write(image), options.fileSystem), null, DataSource.NETWORK)
    }

    private suspend fun serverPreview(): ByteArray? =
        calls.newCall(Request.Builder().url(still.previewUrl).build()).answer().use { response ->
            when {
                response.isSuccessful -> response.body.bytes()
                // Asking on with a refused password would count towards the server's throttling.
                response.code == 401 -> throw NextcloudHttpException(401)
                else -> null
            }
        }

    private suspend fun firstFrame(): ByteArray = AT_ONCE.withPermit {
        coroutineScope {
            val video = RemoteVideo(calls, still.videoUrl)
            val work = async(Dispatchers.IO) { video.use(::frame) }
            try {
                work.await()
            } catch (e: CancellationException) {
                video.close()
                throw e
            }
        }
    }

    private fun frame(video: MediaDataSource): ByteArray {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(video)
            val frame = retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, SIZE_PX, SIZE_PX)
                ?: throw IOException("No frame in this video")
            return ByteArrayOutputStream().also { frame.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
        } catch (e: RuntimeException) {
            throw IOException("Unreadable video", e) // How the retriever reports any failure.
        } finally {
            retriever.release()
        }
    }

    class Factory(private val calls: () -> Call.Factory) : Fetcher.Factory<VideoStill> {
        override fun create(data: VideoStill, options: Options, imageLoader: ImageLoader): Fetcher =
            VideoStillFetcher(data, options, imageLoader, calls())
    }

    private companion object {
        const val SIZE_PX = 1024
        val AT_ONCE = Semaphore(2)
    }
}

/** Reads a video on the server piece by piece, and never more than [limit] bytes of it. */
internal class RemoteVideo(
    private val calls: Call.Factory,
    private val url: String,
    private val limit: Long = 24L * 1024 * 1024,
) : MediaDataSource() {
    private val pieces = object : LinkedHashMap<Long, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Long, ByteArray>) = size > KEPT
    }
    private var total = -1L
    private var fetched = 0L

    @Volatile private var closed = false
    @Volatile private var call: Call? = null

    @Synchronized
    override fun getSize(): Long {
        if (total < 0) piece(0)
        return total
    }

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (position < 0 || (total >= 0 && position >= total)) return -1
        val bytes = piece(position / PIECE)
        val start = (position % PIECE).toInt()
        val count = minOf(size, bytes.size - start)
        if (count <= 0) return -1
        bytes.copyInto(buffer, offset, start, start + count)
        return count
    }

    private fun piece(index: Long): ByteArray = pieces[index] ?: run {
        if (closed) throw IOException("Closed")
        if (fetched >= limit) throw IOException("The first frame takes too much of this video")
        val from = index * PIECE
        val request = Request.Builder().url(url).header("Range", "bytes=$from-${from + PIECE - 1}").build()
        val next = calls.newCall(request).also { call = it }
        if (closed) next.cancel()
        next.execute().use { response ->
            // 200 would be the whole video.
            if (response.code != 206) throw NextcloudHttpException(response.code)
            total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: throw IOException("Unknown size")
            val source = response.body.source()
            source.request(PIECE)
            source.buffer.readByteArray(minOf(PIECE, source.buffer.size))
        }.also {
            fetched += it.size
            pieces[index] = it
        }
    }

    /** Not synchronized: it has to get through while a piece is being fetched. */
    override fun close() {
        closed = true
        call?.cancel()
    }

    companion object {
        const val PIECE = 256L * 1024
        private const val KEPT = 16
    }
}

private suspend fun Call.answer(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) = continuation.resume(response) { _, late, _ -> late.close() }
    })
}
