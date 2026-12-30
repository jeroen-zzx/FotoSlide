package io.github.jeroenzzx.fotoslide.ui

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.R
import io.github.jeroenzzx.fotoslide.data.MediaEntry

/** Keeps the selection when the phone is folded; a huge one would not fit in the saved state. */
val pickedSaver = listSaver<Set<String>, String>(save = { if (it.size <= 2000) it.toList() else emptyList() }, restore = { it.toSet() })

/**
 * Many photos at once. A tap opens one, or once some are selected, adds it to them or takes it out.
 * Holding one selects it, and moving on without letting go selects everything in between; at the
 * top or bottom edge the grid scrolls along.
 */
@Composable
fun PhotoGrid(
    model: MainViewModel, entries: List<MediaEntry>, picked: Set<String>, isFavorite: (MediaEntry) -> Boolean, state: LazyGridState, onPick: (Set<String>) -> Unit, onOpen: (MediaEntry) -> Unit,
) {
    val shown by rememberUpdatedState(entries)
    val current by rememberUpdatedState(picked)
    val pick by rememberUpdatedState(onPick)
    val openPhoto by rememberUpdatedState(onOpen)
    val haptics = LocalHapticFeedback.current

    var from by remember { mutableStateOf<Int?>(null) }
    var before by remember { mutableStateOf(emptySet<String>()) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var scroll by remember { mutableFloatStateOf(0f) }

    // The grid has no padding of its own, so its items are placed in the finger's coordinates.
    fun indexAt(position: Offset): Int? = state.layoutInfo.visibleItemsInfo.firstOrNull {
        position.x >= it.offset.x && position.x < it.offset.x + it.size.width && position.y >= it.offset.y && position.y < it.offset.y + it.size.height
    }?.index?.takeIf { it in shown.indices }

    fun extend() {
        val start = from ?: return
        val end = indexAt(finger) ?: return
        val range = shown.subList(minOf(start, end), minOf(maxOf(start, end) + 1, shown.size))
        pick(before + range.map(MediaEntry::id))
    }

    fun tap(entry: MediaEntry) = when {
        current.isEmpty() -> openPhoto(entry)
        entry.id in current -> pick(current - entry.id)
        else -> pick(current + entry.id)
    }

    val scrolling by remember { derivedStateOf { scroll != 0f } }
    LaunchedEffect(scrolling) {
        while (scrolling) {
            withFrameNanos { }
            state.scrollBy(scroll)
            extend()
        }
    }

    LazyVerticalGrid(
        GridCells.Adaptive(104.dp),
        Modifier.fillMaxSize().padding(horizontal = 4.dp)
            .pointerInput(state) {
                // Letting go after holding is no tap.
                var pressedAt = 0L
                detectTapGestures(
                    onPress = { pressedAt = System.nanoTime() },
                    onTap = { position ->
                        val held = System.nanoTime() - pressedAt >= viewConfiguration.longPressTimeoutMillis * 1_000_000
                        if (!held) indexAt(position)?.let { tap(shown[it]) }
                    },
                )
            }
            .pointerInput(state) {
                val edge = 56.dp.toPx()
                val speed = 14.dp.toPx()
                fun stop() {
                    from = null
                    scroll = 0f
                }
                detectDragGesturesAfterLongPress(
                    onDragStart = { position ->
                        finger = position
                        before = current
                        from = indexAt(position)
                        if (from != null) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        extend()
                    },
                    onDragEnd = ::stop,
                    onDragCancel = ::stop,
                    onDrag = { change, _ ->
                        change.consume()
                        finger = change.position
                        scroll = when {
                            from == null -> 0f
                            finger.y < edge -> -speed * (1 - finger.y / edge).coerceIn(0f, 1f)
                            finger.y > size.height - edge -> speed * (1 - (size.height - finger.y) / edge).coerceIn(0f, 1f)
                            else -> 0f
                        }
                        extend()
                    },
                )
            },
        state = state,
        // Otherwise the grid takes the finger back to scroll, and the selection stops growing.
        userScrollEnabled = from == null,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        items(entries, key = MediaEntry::id) { entry ->
            Cell(model, entry, entry.id in picked, isFavorite(entry), { tap(entry) }) { pick(current + entry.id) }
        }
    }
}

@Composable
private fun Cell(model: MainViewModel, entry: MediaEntry, isPicked: Boolean, isFavorite: Boolean, onTap: () -> Unit, onHold: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.aspectRatio(1f).background(colors.surfaceContainerHigh)
            // Touch is handled by the grid as a whole; this is for screen readers.
            .semantics(mergeDescendants = true) {
                contentDescription = entry.name
                selected = isPicked
                onClick { onTap(); true }
                onLongClick { onHold(); true }
            },
    ) {
        AsyncImage(model.preview(entry, MainViewModel.THUMBNAIL), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (entry.isVideo) Icon(painterResource(R.drawable.ic_play), null, Modifier.align(Alignment.TopEnd).padding(4.dp))
        if (isFavorite) Heart()
        if (isPicked) Picked()
    }
}

/** Marks a favourite. The dark circle keeps it visible on a light photo. */
@Composable
fun BoxScope.Heart() = Box(Modifier.align(Alignment.BottomEnd).padding(4.dp).size(22.dp).background(Fold.Obsidian.copy(alpha = 0.6f), CircleShape), Alignment.Center) {
    Icon(painterResource(R.drawable.ic_heart_full), stringResource(R.string.favorite), Modifier.size(12.dp), tint = Fold.Sand)
}

/** Over a photo that is selected: darker, with a check. */
@Composable
fun BoxScope.Picked() {
    Box(Modifier.matchParentSize().background(Fold.Obsidian.copy(alpha = 0.5f)))
    Box(Modifier.align(Alignment.TopStart).padding(8.dp).size(24.dp).background(Fold.Sand, CircleShape), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp), tint = Fold.Obsidian)
    }
}

/** Stands in for the top row while photos are selected. */
@Composable
fun SelectionRow(selection: List<MediaEntry>, allFavorite: Boolean, onClear: () -> Unit, onAll: () -> Unit, onFavorite: () -> Unit, onShare: () -> Unit, onTrash: () -> Unit) {
    Strip {
        IconButton(onClear) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.select_none)) }
        Column(Modifier.weight(1f)) {
            Text(pluralStringResource(R.plurals.selected, selection.size, selection.size), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(totalSize(selection), style = MaterialTheme.typography.bodySmall, color = Fold.Quiet, maxLines = 1)
        }
        QuietButton(stringResource(R.string.select_all), onAll)
        HeartButton(allFavorite, onFavorite)
        IconButton(onShare) { Icon(painterResource(R.drawable.ic_share), stringResource(R.string.share)) }
        IconButton(onTrash) { Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error) }
    }
}

@Composable
fun HeartButton(isFavorite: Boolean, onClick: () -> Unit) = IconButton(onClick) {
    Icon(
        painterResource(if (isFavorite) R.drawable.ic_heart_full else R.drawable.ic_heart),
        stringResource(if (isFavorite) R.string.favorite_remove else R.string.favorite_add),
    )
}

/** How much room these take together. */
@Composable
fun totalSize(entries: List<MediaEntry>): String {
    val context = LocalContext.current
    return remember(entries) { Formatter.formatShortFileSize(context, entries.sumOf(MediaEntry::sizeBytes)) }
}

/**
 * What is said about the photos, on glass, because the bronze line may pass right behind it. The glass is a sheet of its
 * own under the words: they change with every swipe, and it needn't be drawn again for that.
 */
@Composable
fun OnGlass(content: @Composable RowScope.() -> Unit) = Box(Modifier.fillMaxWidth().padding(8.dp)) {
    Box(Modifier.matchParentSize().glass())
    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

/** The date at the top of the grid, and how much there is. */
@Composable
fun GridCaption(entries: List<MediaEntry>, state: LazyGridState, loading: Boolean, bySize: Boolean, onDate: () -> Unit) {
    val first by remember(state) { derivedStateOf { state.firstVisibleItemIndex } }
    val entry = entries.getOrNull(first) ?: return
    val style = MaterialTheme.typography.bodyMedium
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    OnGlass {
        if (bySize) SizeAndDate(entry) else DateButton(entry, onDate)
        Spacer(Modifier.weight(1f))
        val count = pluralStringResource(R.plurals.count_photos, entries.size, entries.size)
        Text("$count${if (loading) "…" else ""} · ${totalSize(entries)}", Modifier.padding(end = 8.dp), style = style, color = color)
    }
}
