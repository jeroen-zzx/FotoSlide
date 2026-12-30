package io.github.jeroenzzx.fotoslide.data

import java.io.File
import java.io.IOException

/**
 * What a picture looks like, in 128 answers: whether it gets darker going right, and going down, in each of 8 x 8 places.
 * Another size, format or compression changes few of them, and another picture about half.
 */
data class Fingerprint(val right: Long, val down: Long) {
    fun distance(other: Fingerprint): Int = (right xor other.right).countOneBits() + (down xor other.down).countOneBits()

    companion object {
        private const val SIDE = 9

        /** Of a picture in ARGB pixels, or null when it is too small to tell. */
        fun of(pixels: IntArray, width: Int, height: Int): Fingerprint? {
            if (width < SIDE || height < SIDE) return null
            val light = Array(SIDE) { row -> LongArray(SIDE) { column -> light(pixels, width, height, row, column) } }
            var right = 0L
            var down = 0L
            for (row in 0 until SIDE - 1) for (column in 0 until SIDE - 1) {
                right = right shl 1 or if (light[row][column] > light[row][column + 1]) 1L else 0L
                down = down shl 1 or if (light[row][column] > light[row + 1][column]) 1L else 0L
            }
            return Fingerprint(right, down)
        }

        /** How light one part of the picture is, in thousandths. */
        private fun light(pixels: IntArray, width: Int, height: Int, row: Int, column: Int): Long {
            val top = row * height / SIDE
            val bottom = (row + 1) * height / SIDE
            val left = column * width / SIDE
            val end = (column + 1) * width / SIDE
            var sum = 0L
            for (y in top until bottom) for (x in left until end) {
                val pixel = pixels[y * width + x]
                sum += 299 * (pixel shr 16 and 0xFF) + 587 * (pixel shr 8 and 0xFF) + 114 * (pixel and 0xFF)
            }
            return sum / ((bottom - top) * (end - left))
        }
    }
}

/** Photos that show the same, or nearly. [isCopy] when their files are equally large as well, so most likely the same file. */
data class DuplicateGroup(val entries: List<MediaEntry>, val isCopy: Boolean) {
    val ids: Set<String> get() = entries.mapTo(HashSet(), MediaEntry::id)
}

/** Finds photos that are there more than once. Free of Android, so the rules can be unit-tested. */
object Duplicates {
    /** Shots this close together may be of the same thing. */
    private const val BURST_MILLIS = 3_000L
    /** More than this in one go is no burst but an import, which gave every file the same time. */
    private const val MAX_BURST = 30
    /** A name shared by more than this says nothing. */
    private const val MAX_NAMESAKES = 10
    private const val SHORTEST_NAME = 5
    /** Out of 128. Unrelated photos are around 64 apart. */
    const val ALIKE = 18

    private val ADDED = Regex("""(\s*\(\d+\)|[ _-](copy|kopie|edited|bewerkt)( \d+)?|~\d+)$""")
    private val ORIGINALS = listOf("image/heic", "image/heif", "image/avif", "image/x-", "image/dng", "image/tiff")

    /**
     * Sets of photos that may be the same, newest first: equally large files, shots of the same moment, and files of the
     * same name. Only these need to be looked at, which spares the server making previews of everything. Videos are only
     * compared by size.
     */
    fun candidates(entries: List<MediaEntry>): List<List<MediaEntry>> {
        val sorted = entries.distinctBy(MediaEntry::id).sortedWith(NEWEST_FIRST)
        val leader = IntArray(sorted.size) { it }
        fun find(index: Int): Int {
            var at = index
            while (leader[at] != at) {
                leader[at] = leader[leader[at]]
                at = leader[at]
            }
            return at
        }
        fun link(indexes: List<Int>) = indexes.forEach { leader[find(it)] = find(indexes.first()) }

        sorted.indices.filter { sorted[it].sizeBytes > 0 }.groupBy { sorted[it].isVideo to sorted[it].sizeBytes }.values.forEach(::link)
        val photos = sorted.indices.filterNot { sorted[it].isVideo }
        photos.groupBy { plainName(sorted[it].name) }.filter { (name, same) -> name.length >= SHORTEST_NAME && same.size <= MAX_NAMESAKES }.values.forEach(::link)
        var burst = ArrayList<Int>()
        for (index in photos) {
            if (burst.isNotEmpty() && sorted[burst.last()].dateMillis - sorted[index].dateMillis > BURST_MILLIS) {
                if (burst.size <= MAX_BURST) link(burst)
                burst = ArrayList()
            }
            burst += index
        }
        if (burst.size in 1..MAX_BURST) link(burst)
        return sorted.indices.groupBy(::find).values.filter { it.size > 1 }.map { set -> set.map(sorted::get) }.sortedWith(compareBy(NEWEST_FIRST) { it.first() })
    }

    /** The photos in a set of [candidates] that really look the same. [print] is null for one that couldn't be looked at. */
    fun groups(candidates: List<MediaEntry>, print: (MediaEntry) -> Fingerprint?): List<DuplicateGroup> {
        val groups = ArrayList<MutableList<MediaEntry>>()
        // Each has to look like the first one, so a series that slowly changes doesn't become one large group.
        for (entry in candidates) (groups.firstOrNull { same(it.first(), entry, print) } ?: ArrayList<MediaEntry>().also(groups::add)) += entry
        return groups.filter { it.size > 1 }.map { group -> DuplicateGroup(group, group.all { it.sizeBytes == group.first().sizeBytes }) }
    }

    private fun same(one: MediaEntry, other: MediaEntry, print: (MediaEntry) -> Fingerprint?): Boolean {
        if (one.isVideo != other.isVideo) return false
        if (one.isVideo) return one.sizeBytes == other.sizeBytes
        return (print(one) ?: return false).distance(print(other) ?: return false) <= ALIKE
    }

    /** Best first: the most pixels, the camera's own format, in an album, the largest file, the name without "(1)", the oldest. */
    fun ranked(group: List<MediaEntry>, inAlbum: (MediaEntry) -> Boolean): List<MediaEntry> {
        val measured = group.all { it.width > 0 && it.height > 0 }
        return group.sortedWith(
            compareByDescending<MediaEntry> { if (measured) it.width.toLong() * it.height else 0L }
                .thenByDescending { entry -> ORIGINALS.any(entry.mimeType::startsWith) }
                .thenByDescending(inAlbum)
                .thenByDescending(MediaEntry::sizeBytes)
                .thenBy { it.name.length }
                .thenBy(MediaEntry::dateMillis)
                .thenBy(MediaEntry::id),
        )
    }

    /** What is left of [found]: without photos that are to be deleted, and without groups the user wants to keep whole. */
    fun open(found: List<DuplicateGroup>, trash: List<MediaEntry>, kept: Set<Set<String>>): List<DuplicateGroup> {
        val gone = trash.mapTo(HashSet()) { it.source to it.id }
        return found.map { group -> group.copy(entries = group.entries.filter { (it.source to it.id) !in gone }) }
            .filter { group -> group.entries.size > 1 && kept.none { it.containsAll(group.ids) } }
    }

    /** The name without what a phone, a download or an editor adds to a copy's. */
    internal fun plainName(name: String): String {
        var plain = name.substringBeforeLast('.').lowercase()
        while (true) plain = plain.replace(ADDED, "").also { if (it == plain) return it.replace(Regex("^img_e(?=\\d)"), "img_") }
    }
}

/** Remembers fingerprints, so a second search hardly asks the server anything. */
class PrintCache(private val file: File) {
    fun load(): Map<String, Fingerprint> = try {
        file.readLines().associate { line ->
            val (key, right, down) = line.split(' ')
            key to Fingerprint(right.toULong(16).toLong(), down.toULong(16).toLong())
        }
    } catch (_: Exception) {
        emptyMap() // Missing or damaged: the photos are just looked at again.
    }

    fun save(prints: Map<String, Fingerprint>) {
        try {
            val temporary = File(file.path + ".new")
            temporary.writeText(prints.entries.joinToString("\n") { (key, print) -> "$key ${print.right.toULong().toString(16)} ${print.down.toULong().toString(16)}" })
            temporary.renameTo(file)
        } catch (_: IOException) {
            // Only a shortcut for next time.
        }
    }

    fun clear() {
        file.delete()
    }

    companion object {
        /** A changed file has another key. */
        fun key(entry: MediaEntry): String =
            if (entry.source == Source.CLOUD) "${entry.id}:${entry.etag.filterNot(Char::isWhitespace)}" else "p${entry.id}:${entry.sizeBytes}:${entry.dateMillis}"
    }
}
