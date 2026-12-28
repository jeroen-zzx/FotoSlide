package io.github.jeroenzzx.fotoslide.data

import java.util.Locale

/** A length of time as a player shows it: 0:07, 12:34 or 1:02:03. */
fun clock(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    val (hours, minutes) = seconds / 3600 to seconds / 60 % 60
    return if (hours > 0) String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds % 60)
    else String.format(Locale.ROOT, "%d:%02d", minutes, seconds % 60)
}
