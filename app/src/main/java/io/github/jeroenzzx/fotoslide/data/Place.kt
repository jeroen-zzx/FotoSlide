package io.github.jeroenzzx.fotoslide.data

/** Newest first; the ID decides between photos of the same moment, so the order is always the same. */
val NEWEST_FIRST: Comparator<MediaEntry> = compareByDescending(MediaEntry::dateMillis).thenByDescending(MediaEntry::id)

/**
 * Where the user was. It holds the photo's date as well, so the place is still known once that
 * photo has been sorted or deleted: the next older one then takes over.
 */
data class Place(val id: String, val dateMillis: Long) {
    constructor(entry: MediaEntry) : this(entry.id, entry.dateMillis)

    fun save(): String = "$dateMillis:$id"

    /** The place in a list that is newest first, or null when the photo itself isn't there. */
    fun exactIn(entries: List<MediaEntry>): Int? = entries.indexOfFirst { it.id == id }.takeIf { it >= 0 }

    /** The photo itself, or else the first one after it; at the end of the list the last one. */
    fun nearestIn(entries: List<MediaEntry>): Int = exactIn(entries)
        ?: entries.indexOfFirst { it.dateMillis < dateMillis || (it.dateMillis == dateMillis && it.id < id) }.takeIf { it >= 0 }
        ?: entries.lastIndex.coerceAtLeast(0)

    companion object {
        fun from(saved: String?): Place? {
            val date = saved?.substringBefore(':', "")?.toLongOrNull() ?: return null
            return Place(saved.substringAfter(':'), date)
        }
    }
}
