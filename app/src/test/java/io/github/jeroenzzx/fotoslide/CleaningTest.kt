package io.github.jeroenzzx.fotoslide

import io.github.jeroenzzx.fotoslide.data.Blur
import io.github.jeroenzzx.fotoslide.data.BlurCache
import io.github.jeroenzzx.fotoslide.data.Filter
import io.github.jeroenzzx.fotoslide.data.Kind
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.PhotoInfo
import io.github.jeroenzzx.fotoslide.data.Show
import io.github.jeroenzzx.fotoslide.data.SortSession
import io.github.jeroenzzx.fotoslide.data.Source
import io.github.jeroenzzx.fotoslide.data.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.util.Random

/** Favourites, filters, blurred photos and what the camera wrote. */
class CleaningTest {
    private fun photo(id: Int, name: String = "$id.jpg", size: Long = 1000L + id, mime: String = "image/jpeg", favorite: Boolean = false, source: Source = Source.CLOUD) =
        MediaEntry(source, "$id", "/remote.php/dav/files/me/Photos/$name", name, mime, id * 1000L, size, "e$id", isFavorite = favorite)

    private fun List<MediaEntry>.ids() = map { it.id.toInt() }

    @Test
    fun `a favourite is one step to take back`() {
        val photos = listOf(photo(1), photo(2, favorite = true), photo(3))
        val start = SortSession().append(photos)
        assertEquals(listOf(2), photos.filter(start::isFavorite).ids())
        val all = start.favoriteAll(photos, true)
        assertTrue(photos.all(all::isFavorite))
        assertEquals(listOf(1, 3), all.steps.single().parts.map { it.entry.id.toInt() })
        assertEquals(listOf(2), photos.filter(all.undo()::isFavorite).ids())
        assertTrue(all.favoriteAll(photos, true).steps.size == 1)
    }

    @Test
    fun `a new listing knows better, and phone and server are apart`() {
        val session = SortSession().append(listOf(photo(1, favorite = true)))
        assertFalse(session.isFavorite(photo(1, source = Source.PHONE)))
        assertFalse(session.listed(listOf(photo(1))).isFavorite(photo(1)))
    }

    @Test
    fun `favourites are shown until they no longer are`() {
        val session = SortSession().append(listOf(photo(1, favorite = true), photo(2, favorite = true)))
        val off = session.favoriteAll(listOf(photo(1)), false)
        assertEquals(listOf(2), off.remaining(Show.Favorites).ids())
        assertEquals(listOf(2, 1), off.remaining(Show.Favorites, setOf("1")).ids())
        assertEquals(Show.Favorites, Show.from(Show.Favorites.save()))
    }

    @Test
    fun `what stays of duplicates takes over the heart`() {
        val (one, two) = listOf(photo(1), photo(2, favorite = true))
        val session = SortSession().append(listOf(one, two)).keep(listOf(one), listOf(two))
        assertTrue(session.isFavorite(one))
        assertFalse(session.undo().isFavorite(one))
        assertTrue("really deleted, so nothing takes the heart away again", session.finished(listOf(two)).run { isFavorite(one) && steps.none { it is Step.Favored } })
        assertTrue(SortSession().append(listOf(one, two)).keep(listOf(two), listOf(one)).steps.single() is Step.Trashed)
    }

    @Test
    fun `screenshots are known by name or folder`() {
        for (name in listOf("Screenshot_20260101_120000.jpg", "Schermafbeelding 2026-01-01.png", "Screen Shot 2020.png", "Screen_Recording_2026.mp4", "IMG_0042.PNG", "IMG_0042 (1).png", "Schermopname.mov")) {
            assertTrue(name, Filter.isScreenshot(photo(1, name)))
        }
        for (name in listOf("IMG_0042.HEIC", "IMG_0042.jpg", "20260101_120000.jpg", "logo.png", "Sunscreen.jpg")) assertFalse(name, Filter.isScreenshot(photo(1, name)))
        assertTrue(Filter.isScreenshot(photo(1).copy(source = Source.PHONE, folder = "DCIM/Screenshots/")))
    }

    @Test
    fun `a filter leaves one kind, largest first if wanted`() {
        val photos = listOf(photo(4, size = 5), photo(3, "a.mp4", 900, "video/mp4"), photo(2, "Screenshot_1.png", 20), photo(1, size = 700))
        assertEquals(photos, Filter().of(photos, emptySet()))
        assertEquals(listOf(3, 1, 2, 4), Filter(largestFirst = true).of(photos, emptySet()).ids())
        assertEquals(listOf(3), Filter(Kind.VIDEOS).of(photos, emptySet()).ids())
        assertEquals(listOf(4, 2), Filter(Kind.SCREENSHOTS).of(photos, emptySet(), setOf("4")).ids())
        assertEquals(listOf(4, 1), Filter(Kind.BLURRY).of(photos, setOf("1", "4")).ids())
        for (filter in listOf(Filter(), Filter(Kind.BLURRY, true))) assertEquals(filter, Filter.from(filter.save()))
        assertEquals(Filter(), Filter.from("SOMETHING,maybe"))
    }

    /** Blocks of random greys, smeared out over [across] and [down] pixels. */
    private fun picture(across: Int, down: Int, side: Int = 512, contrast: Int = 200): IntArray {
        val random = Random(1)
        val block = 24
        val greys = List(900) { 20 + random.nextInt(contrast) }
        fun grey(x: Int, y: Int) = greys[(y / block) * 30 + x / block]
        return IntArray(side * side) { at ->
            var sum = 0
            for (y in 0 until down) for (x in 0 until across) sum += grey((at % side + x).coerceAtMost(side - 1), (at / side + y).coerceAtMost(side - 1))
            (sum / (across * down)).let { it shl 16 or (it shl 8) or it }
        }
    }

    private fun width(across: Int, down: Int, contrast: Int = 200) = Blur.width(picture(across, down, contrast = contrast), 512, 512)

    @Test
    fun `sharp edges are narrow and blurred ones wide, also when the camera moved one way`() {
        assertTrue(width(1, 1)!! < 1.5f)
        assertTrue(width(12, 12)!! > Blur.BLURRED)
        assertTrue(width(12, 1)!! > Blur.BLURRED)
        assertTrue(width(1, 12)!! > Blur.BLURRED)
        assertNull("nothing to judge by", width(1, 1, contrast = 10))
    }

    @Test
    fun `one sharp face makes a photo sharp`() {
        val sharp = picture(1, 1)
        val blurred = picture(12, 12)
        val portrait = IntArray(sharp.size) { if (it % 512 in 160..350 && it / 512 in 160..350) sharp[it] else blurred[it] }
        assertTrue(Blur.width(portrait, 512, 512)!! < 2f)
    }

    @Test
    fun `remembers how blurred photos are`() {
        val file = File.createTempFile("blur", ".txt")
        val widths = mapOf("1:abc" to 0f, "2:def" to 5.25f)
        BlurCache(file).save(widths)
        assertEquals(widths, BlurCache(file).load())
        file.writeText("broken")
        assertTrue(BlurCache(file).load().isEmpty())
        file.delete()
    }

    @Test
    fun `finds what the camera wrote, past the same name elsewhere`() {
        val name = "Exif\u0000\u0000".toByteArray()
        val tiff = byteArrayOf(0x4D, 0x4D, 0, 0x2A, 0, 0)
        assertEquals(20, PhotoInfo.exifAt(ByteArray(4) + name + ByteArray(10) + name + tiff))
        assertNull(PhotoInfo.exifAt(ByteArray(4) + name + ByteArray(40)))
        assertNull(PhotoInfo.exifAt(ByteArray(3)))
    }

    @Test
    fun `writes down camera and exposure as people do`() {
        assertEquals("Apple iPhone 15", PhotoInfo.camera("Apple", "iPhone 15"))
        assertEquals("Canon EOS R6", PhotoInfo.camera("Canon", "Canon EOS R6"))
        assertEquals("Samsung SM-F966B", PhotoInfo.camera("samsung", "SM-F966B"))
        assertNull(PhotoInfo.camera(null, null))
        assertTrue(PhotoInfo.exposure(1 / 120.0, 1.8, 100, 26)!!.matches(Regex("""1/120 s, f/1[.,]8, ISO 100, 26 mm""")))
        assertNull(PhotoInfo.exposure(0.0, 0.0, 0, 0))
        assertEquals(LocalDateTime.of(2024, 1, 3, 10, 15), PhotoInfo.date("2024:01:03 10:15:00"))
        assertNull(PhotoInfo.date("0000:00:00 00:00:00"))
    }
}
