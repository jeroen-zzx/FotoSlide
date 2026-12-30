package io.github.jeroenzzx.fotoslide

import android.content.Context
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.jeroenzzx.fotoslide.data.DuplicateGroup
import io.github.jeroenzzx.fotoslide.data.Duplicates
import io.github.jeroenzzx.fotoslide.data.Fingerprint
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.PrintCache
import io.github.jeroenzzx.fotoslide.data.SortSession
import io.github.jeroenzzx.fotoslide.data.Source
import io.github.jeroenzzx.fotoslide.data.Step
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** What the search for duplicates found so far. */
data class Found(
    val searching: Boolean = false,
    /** Whether a search was finished. */
    val searched: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    /** Photos there was no picture of, so they weren't compared. */
    val missed: Int = 0,
    val groups: List<DuplicateGroup> = emptyList(),
    /** Groups the user keeps whole, by file ID. */
    val kept: Set<Set<String>> = emptySet(),
    val choices: List<Choice> = emptyList(),
) {
    /** Not once something else was done since, or what went is really deleted. */
    fun canUndo(session: SortSession): Boolean = choices.lastOrNull()?.let { it.step == null || it.step == session.steps.lastOrNull() } ?: false

    /** A choice about a group: what was deleted, if anything, and what isn't to be asked about again. */
    data class Choice(val step: Step?, val kept: Set<String>?)
}

/** Looks for photos that are there more than once, by comparing small previews of the likely ones. */
class DuplicateFinder(private val context: Context, private val preview: (MediaEntry) -> Any?) {
    private val mutable = MutableStateFlow(Found())
    val state: StateFlow<Found> = mutable.asStateFlow()
    private val cache = PrintCache(File(context.filesDir, "fingerprints.txt"))

    fun update(change: (Found) -> Found) = mutable.update(change)

    /** Starts afresh, for other photos. */
    fun reset(kept: Set<Set<String>>) {
        mutable.value = Found(kept = kept)
    }

    fun clear() {
        cache.clear()
        reset(emptySet())
    }

    suspend fun search(list: suspend () -> List<MediaEntry>) {
        mutable.update { Found(searching = true, kept = it.kept) }
        try {
            withContext(Dispatchers.IO) { compare(list()) }
            mutable.update { it.copy(searched = true) }
        } finally {
            mutable.update { it.copy(searching = false) }
        }
    }

    private suspend fun compare(entries: List<MediaEntry>) {
        val candidates = Duplicates.candidates(entries)
        val photos = candidates.flatten().filterNot(MediaEntry::isVideo)
        mutable.update { it.copy(total = photos.size) }
        val known = cache.load()
        val prints = ConcurrentHashMap<String, Fingerprint>()
        val missed = AtomicInteger()
        // The server makes three previews at a time. One stays free for what the user is looking at meanwhile.
        val limit = Semaphore(if (photos.firstOrNull()?.source == Source.PHONE) 4 else 2)
        try {
            coroutineScope {
                val looking = photos.associate { entry ->
                    entry.id to async {
                        val key = PrintCache.key(entry)
                        val print = known[key] ?: limit.withPermit { look(entry) }
                        if (print == null) missed.incrementAndGet() else prints[key] = print
                        mutable.update { it.copy(done = it.done + 1, missed = missed.get()) }
                        print
                    }
                }
                for (set in candidates) {
                    val seen = set.filterNot(MediaEntry::isVideo).map { entry -> async { entry.id to looking.getValue(entry.id).await() } }.awaitAll().toMap()
                    val groups = Duplicates.groups(set) { seen[it.id] }
                    if (groups.isNotEmpty()) mutable.update { it.copy(groups = it.groups + groups) }
                }
            }
        } finally {
            // Also when it was stopped halfway: what was looked at needn't be again.
            withContext(NonCancellable) { if (prints.isNotEmpty()) cache.save(known + prints) }
        }
    }

    private suspend fun look(entry: MediaEntry): Fingerprint? {
        // Not in the memory cache, where they would push out what is on the screen.
        val request = ImageRequest.Builder(context).data(preview(entry) ?: return null).size(MainViewModel.THUMBNAIL)
            .allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).build()
        val bitmap = SingletonImageLoader.get(context).execute(request).image?.toBitmap() ?: return null
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return Fingerprint.of(pixels, bitmap.width, bitmap.height)
    }
}
