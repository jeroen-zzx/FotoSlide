package io.github.jeroenzzx.fotoslide.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.data.Album
import kotlinx.coroutines.flow.filterNotNull

/** The lists of albums that each keep their own place. */
enum class AlbumList { BAR, PAGE }

/**
 * Brings a list of albums back to where the user left it, also after the app was closed. It goes by the album rather
 * than by a number, so an album made or hidden meanwhile doesn't shift it, and neither does folding the phone: a new
 * [key] stands for another list with the same albums. [header] is how many items come before the first album.
 */
@Composable
fun KeepPlace(
    model: MainViewModel, list: AlbumList, albums: List<Album>, header: Int = 0, key: Any = Unit,
    first: () -> Int, scrolling: () -> Boolean, jump: (Int) -> Unit,
) {
    val latest by rememberUpdatedState(albums)
    // Loading empties the list, and that is no reason to forget the place.
    LaunchedEffect(albums.isEmpty(), key) {
        if (latest.isEmpty()) return@LaunchedEffect
        val place = latest.indexOfFirst { it.id == model.albumPlace(list) }
        if (place >= 0) jump(place + header)
        snapshotFlow { first().takeIf { !scrolling() } }.filterNotNull().collect { model.keepAlbumPlace(list, latest.getOrNull(it - header)?.id) }
    }
}
