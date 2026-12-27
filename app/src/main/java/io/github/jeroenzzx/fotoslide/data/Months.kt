package io.github.jeroenzzx.fotoslide.data

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/** A month with photos: how many, and the place in the list of the first one. */
data class Month(val month: YearMonth, val first: Int, val count: Int)

/** The months in a list, newest first. */
fun List<MediaEntry>.months(zone: ZoneId = ZoneId.systemDefault()): List<Month> {
    val found = HashMap<YearMonth, Month>()
    forEachIndexed { index, entry ->
        val month = YearMonth.from(Instant.ofEpochMilli(entry.dateMillis).atZone(zone))
        val before = found[month]
        found[month] = before?.copy(count = before.count + 1) ?: Month(month, index, 1)
    }
    return found.values.sortedByDescending(Month::month)
}
