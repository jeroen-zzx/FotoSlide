package io.github.jeroenzzx.fotoslide.ui

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.jeroenzzx.fotoslide.Found
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.R
import io.github.jeroenzzx.fotoslide.UiState
import io.github.jeroenzzx.fotoslide.data.DuplicateGroup
import io.github.jeroenzzx.fotoslide.data.Duplicates
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.Source
import java.text.DateFormat
import java.util.Date

/** Photos that are there more than once, a group at a time: compare them and choose what stays. */
@Composable
fun DuplicatesScreen(model: MainViewModel, state: UiState, onReview: () -> Unit) {
    val found by model.found.collectAsStateWithLifecycle()
    val groups = remember(found.groups, found.kept, state.session.staged.trash) { Duplicates.open(found.groups, state.session.staged.trash, found.kept) }
    var at by rememberSaveable { mutableIntStateOf(0) }
    val index = at.coerceIn(0, groups.lastIndex.coerceAtLeast(0))
    Column(Modifier.fillMaxSize()) {
        BackBar(stringResource(R.string.duplicates)) {
            IconButton(model::undoChoice, enabled = found.canUndo(state.session)) { Icon(painterResource(R.drawable.ic_undo), stringResource(R.string.undo)) }
            if (found.searched) IconButton({ at = 0; model.findDuplicates() }) { Icon(painterResource(R.drawable.ic_refresh), stringResource(R.string.duplicates_again)) }
        }
        if (groups.isEmpty()) return@Column Nothing(model, state, found, state.session.staged.trash.isNotEmpty(), onReview)
        val group = groups[index]
        GroupBar(found, group, index, groups.size) { at = index + it }
        key(group.entries.first().id) { Compare(model, state, group) }
    }
}

/** What there is to say while there is no group to compare. */
@Composable
private fun Nothing(model: MainViewModel, state: UiState, found: Found, waiting: Boolean, onReview: () -> Unit) = Box(Modifier.fillMaxSize().padding(bottom = LocalPlace.current.room)) {
    val missed = found.missed.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.duplicates_missed, it, it) }
    when {
        found.searching -> Notice(
            stringResource(R.string.duplicates_listing), if (found.total > 0) stringResource(R.string.duplicates_comparing, found.done, found.total) else null,
        ) { if (found.total > 0) Gauge(found.done.toFloat() / found.total) else CircularProgressIndicator() }
        !found.searched -> Notice(
            stringResource(R.string.duplicates),
            stringResource(R.string.duplicates_intro) + if (state.source == Source.CLOUD && state.folder != "/") " " + stringResource(R.string.duplicates_in, state.folder) else "",
        ) {
            PrimaryButton(stringResource(R.string.duplicates_find), model::findDuplicates)
        }
        found.choices.isNotEmpty() -> Notice(
            stringResource(R.string.duplicates_done), listOfNotNull(if (waiting) stringResource(R.string.duplicates_waiting) else null, missed).joinToString(" ").ifEmpty { null },
        ) {
            if (waiting) PrimaryButton(stringResource(R.string.review_title), onReview)
        }
        else -> Notice(stringResource(R.string.duplicates_none), missed) { QuietButton(stringResource(R.string.duplicates_again), model::findDuplicates) }
    }
}

/** Which group this is, and the way to the others. */
@Composable
private fun GroupBar(found: Found, group: DuplicateGroup, index: Int, count: Int, onMove: (Int) -> Unit) = Column(
    Modifier.fillMaxWidth().padding(8.dp).glass().padding(4.dp),
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton({ onMove(-1) }, enabled = index > 0) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.duplicates_previous)) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(if (found.searching) R.string.position_loading else R.string.position, index + 1, count), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(if (group.isCopy) R.string.duplicates_copy else R.string.duplicates_alike),
                style = MaterialTheme.typography.bodySmall, color = Fold.Quiet, textAlign = TextAlign.Center,
            )
        }
        IconButton({ onMove(1) }, enabled = index < count - 1) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.duplicates_next), Modifier.rotate(180f)) }
    }
    if (found.searching && found.total > 0) Gauge(found.done.toFloat() / found.total, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), height = 2.dp)
}

@Composable
private fun Compare(model: MainViewModel, state: UiState, group: DuplicateGroup) {
    val entries = remember(group, state.session.members) { Duplicates.ranked(group.entries) { state.session.albumsOf(it).isNotEmpty() } }
    // Until the user chooses, only the best one stays, also when that turns out to be another once the albums are known.
    var chosen by remember { mutableStateOf<Set<String>?>(null) }
    val staying = chosen?.intersect(group.ids) ?: setOf(entries.first().id)
    val wide = LocalPlace.current.wide
    // Unfolded two are side by side; on the cover screen a tap swaps one for the next in the same place.
    var inView by remember(entries) { mutableStateOf(listOf(0, 1)) }
    val shown = if (wide) inView.sorted() else inView.take(1)
    // Zooming goes for all of them, so the same detail can be compared.
    val zoom = remember { Zoom() }
    val next by rememberUpdatedState {
        if (!wide) inView = listOf((inView.first() + 1) % entries.size, inView.first())
    }
    fun view(index: Int) {
        if (index !in shown) inView = listOf(index, inView.first())
    }
    Column(Modifier.fillMaxSize().padding(bottom = LocalPlace.current.room)) {
        Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp)) {
            shown.forEach { index -> key(entries[index].id) { Picture(model, entries[index], index, entries.size, zoom) { next() } } }
        }
        LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(entries, key = { _, entry -> entry.id }) { index, entry ->
                Card(model, state, entry, index, index in shown, entry.id in staying, { view(index) }) { stays ->
                    chosen = if (stays) staying + entry.id else staying - entry.id
                }
            }
        }
        // Without knowing the albums, the one that stays couldn't take them over.
        val ready = state.source == Source.PHONE || state.albumsReady
        if (!ready) {
            Text(
                stringResource(R.string.duplicates_albums), Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp).glass().padding(12.dp, 6.dp),
                style = MaterialTheme.typography.bodySmall, color = Fold.Quiet,
            )
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            SecondaryButton(stringResource(R.string.duplicates_keep_all), { model.keepOf(group, entries) }, Modifier.heightIn(min = 52.dp))
            PrimaryButton(
                stringResource(R.string.duplicates_keep, staying.size, entries.size - staying.size),
                { model.keepOf(group, entries.filter { it.id in staying }) },
                Modifier.weight(1f), enabled = ready && staying.isNotEmpty() && staying.size < entries.size,
            )
        }
    }
}

@Composable
private fun RowScope.Picture(model: MainViewModel, entry: MediaEntry, index: Int, count: Int, zoom: Zoom, onTap: () -> Unit) = Box(
    Modifier.weight(1f).fillMaxHeight().clipToBounds().onSizeChanged { zoom.size = it }
        .then(if (entry.isVideo) Modifier else remember(zoom) { zoom.gestures(onTap = onTap) }),
    Alignment.Center,
) {
    var failed by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().then(zoom.shown), Alignment.Center) {
        AsyncImage(
            model.preview(entry, PREVIEW_PX), stringResource(R.string.position, index + 1, count) + ", " + entry.name,
            Modifier.fillMaxSize(), contentScale = ContentScale.Fit, onError = { failed = true },
        )
        ZoomedIn(model, entry, zoom)
    }
    if (failed && !entry.isVideo) Text(stringResource(R.string.no_preview), Modifier.glass().padding(12.dp))
    if (entry.isVideo) VideoPlayer(model, entry, true)
    Number(index, Modifier.align(Alignment.TopStart).padding(8.dp))
}

/** Tells which photo above is which card below. */
@Composable
private fun Number(index: Int, modifier: Modifier) = Box(modifier.size(24.dp).background(Fold.Sand, CircleShape), Alignment.Center) {
    Text("${index + 1}", color = Fold.Obsidian, style = MaterialTheme.typography.labelMedium)
}

/** One of the group: what there is to know about it, and whether it stays. */
@Composable
private fun Card(
    model: MainViewModel, state: UiState, entry: MediaEntry, index: Int, inView: Boolean, stays: Boolean, onView: () -> Unit, onStay: (Boolean) -> Unit,
) = Column(Modifier.width(164.dp).glass(bronzeRim = inView).clip(Fold.Corner)) {
    val small = MaterialTheme.typography.bodySmall
    Column(Modifier.focusLine(INSIDE).clickable(onClickLabel = stringResource(R.string.duplicates_view, index + 1), onClick = onView).padding(8.dp)) {
        Row(Modifier.height(56.dp), Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(56.dp).clip(Fold.Corner).background(Fold.Charcoal)) {
                AsyncImage(model.preview(entry, MainViewModel.THUMBNAIL), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Number(index, Modifier.padding(4.dp))
            }
            Column {
                Text(Formatter.formatShortFileSize(LocalContext.current, entry.sizeBytes), style = small, maxLines = 1)
                Text(entry.name.substringAfterLast('.', "").uppercase(), style = small, color = Fold.Quiet, maxLines = 1)
                if (entry.width > 0) Text("${entry.width}×${entry.height}", style = small, color = Fold.Quiet, maxLines = 1)
            }
        }
        Text(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(entry.dateMillis)), Modifier.padding(top = 6.dp), style = small, color = Fold.Quiet, maxLines = 1)
        val inside = state.session.albumsOf(entry)
        val albums = state.albums.filter { it.id in inside }.joinToString { it.name }
        Text(albums.ifEmpty { entry.shownFolder }, style = small, color = if (albums.isEmpty()) Fold.Quiet else Fold.Sand, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Hairline()
    Row(
        Modifier.fillMaxWidth().focusLine(INSIDE).toggleable(stays, role = Role.Checkbox, onValueChange = ticking(onStay)).heightIn(min = 48.dp).padding(horizontal = 12.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        if (stays) Icon(painterResource(R.drawable.ic_check), null) else Icon(painterResource(R.drawable.ic_delete), null, tint = MaterialTheme.colorScheme.error)
        Text(
            stringResource(if (stays) R.string.duplicates_stays else R.string.duplicates_goes),
            style = MaterialTheme.typography.labelLarge, color = if (stays) Fold.Sand else MaterialTheme.colorScheme.error,
        )
    }
}
