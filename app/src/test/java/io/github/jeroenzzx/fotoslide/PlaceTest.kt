package io.github.jeroenzzx.fotoslide

import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.Place
import io.github.jeroenzzx.fotoslide.data.SortSession
import io.github.jeroenzzx.fotoslide.data.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceTest {
    private fun photo(id: Int, date: Long) = MediaEntry(Source.CLOUD, "$id", "/$id", "$id.jpg", "image/jpeg", date, 1)
    private val list = SortSession().append(listOf(photo(1, 10), photo(2, 50))).append(listOf(photo(3, 30), photo(4, 30), photo(5, 20))).entries

    @Test
    fun `photos are in order of when they were taken, whatever order they came in`() =
        assertEquals(listOf("2", "4", "3", "5", "1"), list.map { it.id })

    @Test
    fun `a place outlives its photo`() {
        val place = Place(photo(4, 30))
        assertEquals(1, place.exactIn(list))
        val sorted = list.filter { it.id != "4" }
        assertNull(place.exactIn(sorted))
        assertEquals("3", sorted[place.nearestIn(sorted)].id)
        assertEquals("1", list[Place("9", 5).nearestIn(list)].id)
        assertEquals("2", list[Place("9", 99).nearestIn(list)].id)
        assertEquals(0, place.nearestIn(emptyList()))
    }

    @Test
    fun `a place is saved with its date`() {
        val place = Place("content:7", 123)
        assertEquals(place, Place.from(place.save()))
        assertNull(Place.from("12345"))
        assertNull(Place.from(null))
    }
}
