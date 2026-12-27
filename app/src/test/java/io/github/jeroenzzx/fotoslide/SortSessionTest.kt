package io.github.jeroenzzx.fotoslide

import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.PhoneMedia
import io.github.jeroenzzx.fotoslide.data.Show
import io.github.jeroenzzx.fotoslide.data.SortSession
import io.github.jeroenzzx.fotoslide.data.AlbumCache
import io.github.jeroenzzx.fotoslide.data.months
import io.github.jeroenzzx.fotoslide.data.Source
import io.github.jeroenzzx.fotoslide.data.Staged
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SortSessionTest {
    private fun cloud(id: String) = MediaEntry(Source.CLOUD, id, "/remote.php/dav/files/a/$id.jpg", "$id.jpg", "image/jpeg", 1000 - id.toLong(), 2, "e$id")
    private fun phone(id: String) = MediaEntry(Source.PHONE, id, "content://media/$id", "$id.jpg", "image/jpeg", 1000 - id.toLong(), 2, folder = "DCIM/Camera/")

    @Test
    fun `a trashed photo leaves the list and undo puts it back in place`() {
        val start = SortSession().append(listOf(cloud("1"), cloud("2"), cloud("3")))
        val trashed = start.trash(cloud("2"))
        assertEquals(listOf("1", "3"), trashed.visible.map { it.id })
        assertEquals(trashed, trashed.trash(cloud("2")))
        assertEquals(listOf("1", "2", "3"), trashed.undo().visible.map { it.id })
        assertTrue(trashed.undo().staged.trash.isEmpty())
    }

    @Test
    fun `a photo can be in several albums, and undo works backwards`() {
        val photo = cloud("1")
        val session = SortSession().append(listOf(photo)).toggle(photo, "a").toggle(photo, "b").toggle(photo, "a")
        assertEquals(setOf("b"), session.albumsOf(photo))
        assertEquals(setOf("a", "b"), session.undo().albumsOf(photo))
        assertEquals(setOf("a"), session.undo().undo().albumsOf(photo))
        assertTrue(session.undo().undo().undo().albumsOf(photo).isEmpty())
        assertTrue(session.staged.moves.isEmpty())
    }

    @Test
    fun `a phone file goes to one folder, and choosing it again keeps it in place`() {
        val photo = phone("1")
        val once = SortSession().append(listOf(photo)).toggle(photo, "Pictures/A/")
        val twice = once.toggle(photo, "Pictures/B/")
        assertEquals(setOf("Pictures/B/"), twice.albumsOf(photo))
        assertEquals(setOf("Pictures/A/"), twice.undo().albumsOf(photo))
        assertTrue(twice.toggle(photo, "Pictures/B/").albumsOf(photo).isEmpty())
        assertTrue(once.toggle(photo, photo.folder).albumsOf(photo).isEmpty())
    }

    @Test
    fun `equal ids on phone and server are different files`() {
        val session = SortSession().append(listOf(cloud("1"))).trash(phone("1"))
        assertEquals(1, session.visible.size)
        assertEquals(1, session.finished(listOf(phone("1"))).entries.size)
    }

    @Test
    fun `finished files are gone for good`() {
        val session = SortSession().append(listOf(cloud("1"), cloud("2"))).trash(cloud("1")).finished(listOf(cloud("1")))
        assertEquals(session, session.undo())
        val inAlbum = SortSession(members = mapOf("a" to setOf("1", "2")))
        assertEquals(setOf("2"), inAlbum.finished(listOf(cloud("1"))).members["a"])
        assertEquals(setOf("1", "2"), inAlbum.finished(listOf(phone("1"))).members["a"])
        assertEquals(listOf("2"), session.entries.map { it.id })
    }

    @Test
    fun `batches never repeat a file, and a staged move follows a changed one`() {
        val changed = phone("1").copy(dateMillis = 9)
        val session = SortSession(staged = Staged(moves = mapOf(phone("1") to "Pictures/A/"))).append(listOf(changed)).append(listOf(changed))
        assertEquals(1, session.entries.size)
        assertEquals(setOf("Pictures/A/"), session.albumsOf(changed))
    }

    @Test
    fun `chooses phone files that are unsorted, all, or in one album`() {
        val files = listOf("DCIM/Camera/", "Pictures/A/", "Download/").mapIndexed { i, folder -> phone("$i").copy(folder = folder) }
        val albums = PhoneMedia.albums(files, emptyList())
        fun ids(show: Show, folder: String) = PhoneMedia.select(files, show, folder, albums).map { it.id }
        assertEquals(listOf("0", "2"), ids(Show.Unsorted, "/"))
        assertEquals(listOf("0"), ids(Show.Unsorted, "DCIM/Camera/"))
        assertEquals(listOf("0", "1", "2"), ids(Show.All, "/"))
        assertEquals(listOf("1"), ids(Show.InAlbum("Pictures/A/"), "DCIM/Camera/"))
        for (show in listOf(Show.Unsorted, Show.All, Show.InAlbum("/x/all"))) assertEquals(show, Show.from(show.save()))
    }

    @Test
    fun `a selection is sorted, and taken back, in one step`() {
        val photos = (1..300).map { cloud("$it") }
        val start = SortSession(members = mapOf("a" to setOf("1"))).append(photos)
        val added = start.toggleAll(photos, "a")
        assertEquals(1, added.steps.size)
        assertEquals(300, added.members.getValue("a").size)
        // The photo that was in the album before stays in it.
        assertEquals(setOf("1"), added.undo().members["a"])
        assertTrue(added.toggleAll(photos, "a").members.getValue("a").isEmpty())
        assertEquals(added.members, added.toggleAll(photos, "a").undo().members)
        assertEquals(start, start.toggleAll(emptyList(), "a"))
    }

    @Test
    fun `a selection is trashed in one step, and finished files leave that step`() {
        val photos = listOf(cloud("1"), cloud("2"), cloud("3"))
        val trashed = SortSession().append(photos).trash(cloud("1")).trashAll(photos)
        assertTrue(trashed.visible.isEmpty())
        assertEquals(3, trashed.staged.trash.size)
        assertEquals(listOf("2", "3"), trashed.undo().visible.map { it.id })
        assertEquals(listOf("3"), trashed.finished(listOf(cloud("1"), cloud("2"))).undo().visible.map { it.id })
    }

    @Test
    fun `the grid keeps only what still fits the choice`() {
        val session = SortSession(members = mapOf("a" to setOf("1"))).append(listOf(cloud("1"), cloud("2"), cloud("3")))
        fun ids(session: SortSession, show: Show) = session.remaining(show).map { it.id }
        assertEquals(listOf("2", "3"), ids(session, Show.Unsorted))
        assertEquals(listOf("1"), ids(session, Show.InAlbum("a")))
        assertEquals(listOf("1", "2", "3"), ids(session, Show.All))
        val sorted = session.toggle(cloud("2"), "a")
        assertEquals(listOf("3"), ids(sorted, Show.Unsorted))
        assertEquals(listOf("2", "3"), sorted.remaining(Show.Unsorted, setOf("2")).map { it.id })
        val local = SortSession().append(listOf(phone("1"), phone("2")))
        assertEquals(listOf("2"), ids(local.toggleAll(listOf(phone("1")), "Pictures/A/"), Show.Unsorted))
        assertEquals(listOf("1", "2"), ids(local.toggleAll(listOf(phone("1")), "Pictures/A/").undo(), Show.Unsorted))
    }

    @Test
    fun `finds the first photo of each month`() {
        fun on(id: String, date: String) = cloud(id).copy(dateMillis = java.time.Instant.parse(date).toEpochMilli())
        val list = listOf(on("1", "2024-02-03T10:00:00Z"), on("2", "2024-02-01T10:00:00Z"), on("3", "2015-07-09T10:00:00Z"), on("4", "2024-01-09T10:00:00Z"))
        assertEquals(listOf("2024-02 0 2", "2024-01 3 1", "2015-07 2 1"), list.months(java.time.ZoneOffset.UTC).map { "${it.month} ${it.first} ${it.count}" })
    }

    @Test
    fun `remembers what is in an album`() {
        val file = java.io.File.createTempFile("albums", ".json")
        val cache = AlbumCache(file)
        val contents = mapOf("/a/" to AlbumCache.Contents(2, "5", setOf("4", "5")), "/b/" to AlbumCache.Contents(0, null, emptySet()))
        cache.save(contents)
        assertEquals(contents, cache.load())
        file.writeText("{broken")
        assertTrue(cache.load().isEmpty())
        cache.clear()
        assertTrue(cache.load().isEmpty())
    }

    @Test
    fun `what is staged survives being saved`() {
        val staged = Staged(listOf(cloud("1"), phone("2")), mapOf(phone("3") to "Pictures/Ünï \"x\"/"))
        assertEquals(staged, Staged.fromJson(staged.toJson()))
    }
}
