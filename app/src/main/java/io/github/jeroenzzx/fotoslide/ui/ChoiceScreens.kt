package io.github.jeroenzzx.fotoslide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.R
import io.github.jeroenzzx.fotoslide.UiState
import io.github.jeroenzzx.fotoslide.data.Album
import io.github.jeroenzzx.fotoslide.data.Kind
import io.github.jeroenzzx.fotoslide.data.Show
import io.github.jeroenzzx.fotoslide.data.Source

/** With fewer albums than this, a search field only takes up room. */
private const val SEARCH_FROM = 8

@Composable
fun Show.label(albums: List<Album>): String = when (this) {
    Show.Unsorted -> stringResource(R.string.show_unsorted)
    Show.All -> stringResource(R.string.show_all)
    Show.Favorites -> stringResource(R.string.show_favorites)
    is Show.InAlbum -> albums.firstOrNull { it.id == albumId }?.name ?: stringResource(R.string.show_album)
}

/** Chooses which photos to go through: unsorted, all, or those in one album. */
@Composable
fun ShowScreen(model: MainViewModel, state: UiState, onDone: () -> Unit) {
    fun choose(show: Show) {
        // Choosing the same again looks for changes made elsewhere.
        if (show != state.show) model.choose(show) else model.load()
        onDone()
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        BackBar(stringResource(R.string.show_title), onDone)
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Source.entries.forEach { source ->
                Chip(stringResource(source.label), source == state.source) { if (source != state.source) model.chooseSource(source) }
            }
        }
        var search by rememberSaveable { mutableStateOf("") }
        // While searching the keyboard needs the room.
        if (search.isBlank()) {
            Chips(Kind.entries, state.filter.kind, { it.label }) { model.choose(state.filter.copy(kind = it)) }
            Chips(listOf(false, true), state.filter.largestFirst, { if (it) R.string.order_largest else R.string.order_newest }) { model.choose(state.filter.copy(largestFirst = it)) }
        }
        SearchField(state.albums, search, top = 0.dp) { search = it }
        LazyColumn(
            Modifier.padding(horizontal = 12.dp).widthIn(max = 640.dp).glass(),
            contentPadding = PaddingValues(bottom = LocalPlace.current.room),
        ) {
            if (search.isBlank()) {
                item { ChoiceRow(stringResource(R.string.show_unsorted), stringResource(R.string.show_unsorted_hint), state.show == Show.Unsorted) { choose(Show.Unsorted) } }
                item { ChoiceRow(stringResource(R.string.show_all), null, state.show == Show.All) { choose(Show.All) } }
                item { ChoiceRow(stringResource(R.string.show_favorites), null, state.show == Show.Favorites) { choose(Show.Favorites) } }
                item { Hairline() }
            }
            items(state.albums.matching(search), key = Album::id) { album ->
                val show = Show.InAlbum(album.id)
                val chosen = state.show == show
                AlbumRow(model, state, album, Modifier.selectable(chosen, role = Role.RadioButton) { choose(show) }) { Check(chosen) }
            }
        }
    }
}

@Composable
private fun <T> Chips(all: List<T>, chosen: T, label: (T) -> Int, onChoose: (T) -> Unit) = FlowRow(
    Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(8.dp),
) { all.forEach { Chip(stringResource(label(it)), it == chosen) { onChoose(it) } } }

/** Chooses which albums are in the bar to sort with. */
@Composable
fun BarScreen(model: MainViewModel, state: UiState, onDone: () -> Unit) {
    Column(Modifier.fillMaxSize().imePadding()) {
        BackBar(stringResource(R.string.bar_title), onDone)
        var search by rememberSaveable { mutableStateOf("") }
        Text(stringResource(R.string.bar_hint), Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp).widthIn(max = 640.dp).glass().padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        SearchField(state.albums, search) { search = it }
        val found = state.albums.matching(search)
        // These act on what the search found, so "2015" and then "Hide all" does a whole year.
        Row(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp).glass()) {
            QuietButton(stringResource(R.string.bar_show_all, found.size), { model.setInBar(found.map(Album::id), true) })
            QuietButton(stringResource(R.string.bar_hide_all, found.size), { model.setInBar(found.map(Album::id), false) })
        }
        LazyColumn(
            Modifier.padding(horizontal = 12.dp).widthIn(max = 640.dp).glass(),
            contentPadding = PaddingValues(bottom = LocalPlace.current.room),
        ) {
            items(found, key = Album::id) { album ->
                val shown = album.id !in state.hidden
                AlbumRow(model, state, album, Modifier.toggleable(shown, role = Role.Switch, onValueChange = ticking { model.setInBar(listOf(album.id), it) })) { Toggle(shown) }
            }
        }
    }
}

internal fun List<Album>.matching(search: String) = search.trim().let { text -> filter { it.name.contains(text, ignoreCase = true) } }

@Composable
internal fun SearchField(albums: List<Album>, text: String, top: Dp = 12.dp, onChange: (String) -> Unit) {
    if (albums.size < SEARCH_FROM) return
    OutlinedTextField(
        text, onChange, Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 12.dp).padding(top = top, bottom = 12.dp).glass(),
        // Not a label: that would float above the glass, where the bronze line may pass behind it.
        placeholder = { Text(stringResource(R.string.search_albums)) }, singleLine = true, colors = fieldColours(),
    )
}

@Composable
private fun ChoiceRow(title: String, detail: String?, selected: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().focusLine(INSIDE).selectable(selected, role = Role.RadioButton, onClick = onClick).padding(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Check(selected)
}

@Composable
private fun AlbumRow(model: MainViewModel, state: UiState, album: Album, modifier: Modifier, end: @Composable () -> Unit) = Row(
    Modifier.focusLine(INSIDE).then(modifier).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    Box(
        Modifier.size(48.dp).clip(Fold.Corner).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_album), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        AsyncImage(model.cover(album), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
    Column(Modifier.weight(1f)) {
        Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val size = state.session.members[album.id]?.size ?: album.count
        Text(
            pluralStringResource(R.plurals.count_photos, size, size),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    end()
}
