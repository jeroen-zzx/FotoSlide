package io.github.jeroenzzx.fotoslide

import io.github.jeroenzzx.fotoslide.data.DuplicateGroup
import io.github.jeroenzzx.fotoslide.data.Duplicates
import io.github.jeroenzzx.fotoslide.data.Fingerprint
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.PrintCache
import io.github.jeroenzzx.fotoslide.data.SortSession
import io.github.jeroenzzx.fotoslide.data.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random

class DuplicatesTest {
    private fun photo(id: Int, name: String = "$id.jpg", date: Long = id * 100_000L, size: Long = 1000L + id, mime: String = "image/jpeg", width: Int = 40, height: Int = 30) =
        MediaEntry(Source.CLOUD, "$id", "/$id", name, mime, date, size, "e$id", width = width, height = height)

    private fun ids(sets: List<List<MediaEntry>>) = sets.map { set -> set.map { it.id.toInt() }.sorted() }

    private val one = Fingerprint(0, 0)

    @Test
    fun `equally large files, shots of one moment and namesakes may be the same`() {
        val photos = listOf(
            photo(1), photo(2, size = 1001),
            photo(3, date = 5_000_000), photo(4, date = 5_002_000), photo(5, date = 5_004_000),
            photo(6, "IMG_0006.HEIC"), photo(7, "IMG_0006 (1).jpg"),
            photo(8), photo(9),
        )
        assertEquals(setOf(listOf(1, 2), listOf(3, 4, 5), listOf(6, 7)), ids(Duplicates.candidates(photos)).toSet())
    }

    @Test
    fun `an import that gave every file the same time is no burst`() {
        assertTrue(Duplicates.candidates(List(200) { photo(it, "photo $it.jpg", date = 7_000) }).isEmpty())
    }

    @Test
    fun `a photo and a video are never the same, and videos go by size`() {
        val live = listOf(photo(1, "IMG_1111.HEIC", date = 9), photo(2, "IMG_1111.MOV", date = 9, mime = "video/quicktime"))
        assertTrue(Duplicates.candidates(live).isEmpty())
        val videos = listOf(photo(3, size = 77, mime = "video/mp4"), photo(4, size = 77, mime = "video/mp4"))
        assertEquals(listOf(DuplicateGroup(videos, true)), Duplicates.groups(videos) { null })
    }

    @Test
    fun `names lose what was added to a copy`() {
        for (name in listOf("IMG_1234.HEIC", "img_1234 (2).jpg", "IMG_1234(1).JPG", "IMG_E1234.jpg", "IMG_1234-edited.jpg", "IMG_1234 copy 2.png", "IMG_1234~3.jpg", "IMG_1234-bewerkt(1).jpg")) {
            assertEquals(name, "img_1234", Duplicates.plainName(name))
        }
        assertEquals("20240103_101500", Duplicates.plainName("20240103_101500.jpg"))
    }

    @Test
    fun `only what looks the same is a group, and what could not be looked at is not`() {
        val far = Fingerprint(-1, 0)
        val photos = listOf(photo(1), photo(2), photo(3), photo(4))
        val prints = mapOf("1" to one, "2" to far, "3" to Fingerprint(7, 0))
        val groups = Duplicates.groups(photos) { prints[it.id] }
        assertEquals(listOf(listOf(1, 3)), ids(groups.map { it.entries }))
        assertFalse(groups.single().isCopy)
        assertTrue(Duplicates.groups(photos) { null }.isEmpty())
    }

    @Test
    fun `the best is the one with the most pixels, then the original, then the one in an album`() {
        fun best(vararg photos: MediaEntry, album: String = "") = Duplicates.ranked(photos.toList()) { it.id == album }.first().id
        assertEquals("2", best(photo(1, size = 9_000), photo(2, width = 400, height = 300), album = "1"))
        assertEquals("2", best(photo(1, size = 9_000), photo(2, mime = "image/heic")))
        assertEquals("2", best(photo(1, size = 9_000), photo(2), album = "2"))
        assertEquals("1", best(photo(1, "a.jpg", size = 5), photo(2, "a (1).jpg", size = 5)))
        // One without a known size can't be said to have fewer pixels.
        assertEquals("1", best(photo(1, size = 9_000, width = 0), photo(2, width = 400, height = 300)))
    }

    @Test
    fun `groups go once decided, and come back when that is taken back`() {
        val group = DuplicateGroup(listOf(photo(1), photo(2), photo(3)), false)
        assertEquals(2, Duplicates.open(listOf(group), listOf(photo(1)), emptySet()).single().entries.size)
        assertTrue(Duplicates.open(listOf(group), listOf(photo(1), photo(2)), emptySet()).isEmpty())
        assertTrue(Duplicates.open(listOf(group), listOf(photo(1)), setOf(setOf("2", "3"))).isEmpty())
        assertEquals(1, Duplicates.open(listOf(group), emptyList(), setOf(setOf("2", "3"))).size)
    }

    @Test
    fun `what stays takes over the albums of what goes`() {
        val session = SortSession(listOf(photo(1), photo(2), photo(3)), members = mapOf("/a/" to setOf("2"), "/b/" to setOf("1", "2"), "/c/" to setOf("3")))
        val kept = session.keep(listOf(photo(1)), listOf(photo(2)))
        assertEquals(setOf("/a/", "/b/"), kept.albumsOf(photo(1)))
        assertEquals(listOf("1", "3"), kept.visible.map { it.id }.sorted())
        assertEquals(session, kept.undo())
        // Once the other is gone, there is no way back, and the albums stay.
        val done = kept.finished(listOf(photo(2)))
        assertTrue(done.steps.isEmpty())
        assertEquals(setOf("/a/", "/b/"), done.albumsOf(photo(1)))
    }

    // --- Fingerprints ---

    /** Blobs of light, the same for the same [seed]. */
    private fun picture(seed: Long, width: Int, height: Int, noise: Int = 0, brighter: Int = 0): IntArray {
        val random = Random(seed)
        val blobs = List(12) { floatArrayOf(random.nextFloat(), random.nextFloat(), 0.05f + random.nextFloat() * 0.2f, random.nextFloat() * 160 - 60) }
        val grain = Random(seed + noise)
        return IntArray(width * height) { index ->
            val x = (index % width + 0.5f) / width
            val y = (index / width + 0.5f) / height
            var light = 90f + brighter
            for ((bx, by, r, power) in blobs) light += power * kotlin.math.exp(-((x - bx) * (x - bx) + (y - by) * (y - by)) / (r * r))
            val value = (light + if (noise > 0) grain.nextInt(2 * noise + 1) - noise else 0).toInt().coerceIn(0, 255)
            0xFF shl 24 or (value shl 16) or (value shl 8) or value
        }
    }

    private fun print(seed: Long, width: Int = 256, height: Int = 192, noise: Int = 0, brighter: Int = 0) =
        Fingerprint.of(picture(seed, width, height, noise, brighter), width, height)!!

    @Test
    fun `another size, some grain or a little more light is still the same picture`() {
        fun missed(change: (Long) -> Fingerprint) = (1L..200L).count { print(it).distance(change(it)) > Duplicates.ALIKE }
        assertEquals(0, missed { print(it, 200, 150) })
        assertEquals(0, missed { print(it, brighter = 15) })
        // A plain picture with a lot of grain may slip through.
        assertTrue(missed { print(it, noise = 12) } <= 2)
    }

    @Test
    fun `other pictures are not the same`() {
        val prints = (1L..200L).map { print(it) }
        val alike = prints.indices.sumOf { a -> (a + 1 until prints.size).count { b -> prints[a].distance(prints[b]) <= Duplicates.ALIKE } }
        assertTrue("$alike of 19900 pairs", alike < 10)
        assertNull(Fingerprint.of(IntArray(16), 4, 4))
    }

    @Test
    fun `fingerprints are remembered until a file changes`() {
        val file = File.createTempFile("prints", ".txt")
        val cache = PrintCache(file)
        val prints = mapOf(PrintCache.key(photo(1)) to Fingerprint(-5, 12), PrintCache.key(photo(2)) to one)
        cache.save(prints)
        assertEquals(prints, cache.load())
        assertFalse(PrintCache.key(photo(1).copy(etag = "new")) in cache.load())
        file.writeText("broken")
        assertTrue(cache.load().isEmpty())
        cache.clear()
        assertTrue(cache.load().isEmpty())
    }
}
