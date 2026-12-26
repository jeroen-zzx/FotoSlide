package io.github.jeroenzzx.fotoslide

import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.SortSession
import io.github.jeroenzzx.fotoslide.data.Source
import io.github.jeroenzzx.fotoslide.data.Staged
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SortSessionTest {
    private fun cloud(id: String) = MediaEntry(Source.CLOUD, id, "/remote.php/dav/files/a/$id.jpg", "$id.jpg", "image/jpeg", 1, 2, "e$id")
    private fun phone(id: String) = MediaEntry(Source.PHONE, id, "content://media/$id", "$id.jpg", "image/jpeg", 1, 2, folder = "DCIM/Camera/")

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
    fun `what is staged survives being saved`() {
        val staged = Staged(listOf(cloud("1"), phone("2")), mapOf(phone("3") to "Pictures/Ünï \"x\"/"))
        assertEquals(staged, Staged.fromJson(staged.toJson()))
    }
}
