package io.github.jeroenzzx.fotoslide

import android.content.Context
import io.github.jeroenzzx.fotoslide.data.Blur
import io.github.jeroenzzx.fotoslide.data.BlurCache
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.PrintCache
import io.github.jeroenzzx.fotoslide.data.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Looks for blurred photos, in small previews first and closer where one gives reason to. */
class BlurFinder(private val context: Context, private val preview: (MediaEntry, Int) -> Any?) {
    /** How far the search is. [missed] photos had no preview. */
    data class Progress(val searching: Boolean = true, val done: Int = 0, val total: Int = 0, val missed: Int = 0)

    private val mutableProgress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = mutableProgress.asStateFlow()

    /** The IDs of what was found. Apart from the progress, which changes with every photo. */
    private val mutableFound = MutableStateFlow(emptySet<String>())
    val found: StateFlow<Set<String>> = mutableFound.asStateFlow()
    private val cache = BlurCache(File(context.filesDir, "blur.txt"))

    fun reset() {
        mutableProgress.value = Progress()
        mutableFound.value = emptySet()
    }

    fun clear() {
        cache.clear()
        reset()
    }

    suspend fun search(entries: List<MediaEntry>) = withContext(Dispatchers.IO) {
        val photos = entries.filterNot(MediaEntry::isVideo)
        val known = cache.load()
        val widths = ConcurrentHashMap(known)
        val (old, new) = photos.partition { PrintCache.key(it) in known }
        mutableFound.value = old.filter { known.getValue(PrintCache.key(it)) >= Blur.BLURRED }.mapTo(HashSet(), MediaEntry::id)
        mutableProgress.value = Progress(done = old.size, total = photos.size)
        // The server makes three previews at a time. One stays free for what the user is looking at meanwhile.
        val limit = Semaphore(if (photos.firstOrNull()?.source == Source.PHONE) 4 else 2)
        // In parts, so an app that is closed halfway doesn't start all over.
        for (part in new.chunked(SAVE_EVERY)) {
            try {
                coroutineScope {
                    for (entry in part) launch {
                        val width = limit.withPermit { look(entry) }
                        if (width != null) widths[PrintCache.key(entry)] = width
                        if (width != null && width >= Blur.BLURRED) mutableFound.update { it + entry.id }
                        mutableProgress.update { it.copy(done = it.done + 1, missed = it.missed + if (width == null) 1 else 0) }
                    }
                }
            } finally {
                withContext(NonCancellable) { cache.save(widths) }
            }
        }
        mutableProgress.update { it.copy(searching = false) }
    }

    /** How blurred it is, 0 when there is no reason to think so, or null when it couldn't be looked at. */
    private suspend fun look(entry: MediaEntry): Float? {
        val small = Pixels.of(context, preview(entry, MainViewModel.THUMBNAIL), MainViewModel.THUMBNAIL) ?: return null
        if ((Blur.width(small.argb, small.width, small.height) ?: return 0f) < Blur.SUSPECT) return 0f
        val large = Pixels.of(context, preview(entry, CLOSER), CLOSER) ?: return null
        // Something this small is an icon or a clipping, and those are often soft.
        if (maxOf(large.width, large.height) < SMALLEST) return 0f
        return Blur.width(large.argb, large.width, large.height) ?: 0f
    }

    private companion object {
        const val CLOSER = 1024
        const val SMALLEST = 700
        const val SAVE_EVERY = 100
    }
}
