package io.github.jeroenzzx.fotoslide.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.jeroenzzx.fotoslide.BuildConfig
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.R
import io.github.jeroenzzx.fotoslide.UiState
import io.github.jeroenzzx.fotoslide.data.Album
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.PhoneMedia
import io.github.jeroenzzx.fotoslide.data.Source
import io.github.jeroenzzx.fotoslide.net.NextcloudClient
import kotlinx.coroutines.launch

/** Android refuses a request about more files than this at once; the rest stays staged. */
private const val PHONE_BATCH = 500

@Composable
fun ReviewScreen(model: MainViewModel, state: UiState) {
    val staged = state.session.staged
    val cloud = staged.trash.filter { it.source == Source.CLOUD }
    val phone = staged.trash.filter { it.source == Source.PHONE }
    var confirming by rememberSaveable { mutableStateOf(false) }

    // The files Android is asking about, until it answers.
    var asked by remember { mutableStateOf<() -> Unit>({}) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) asked()
        asked = {}
    }

    Column(Modifier.fillMaxSize()) {
        BackBar(stringResource(R.string.review_title))
        state.progress?.let {
            Text(stringResource(R.string.working, it.done, it.total), Modifier.padding(start = 16.dp, top = 16.dp))
            Gauge(it.done.toFloat() / it.total, Modifier.padding(16.dp))
        }
        if (staged.trash.isEmpty() && staged.moves.isEmpty()) return@Column Notice(stringResource(R.string.review_empty))
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp),
            contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 12.dp + LocalPlace.current.room),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(stringResource(R.string.review_hint), Modifier.glass().padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val busy = state.progress != null
            section(R.string.review_trash_cloud, R.string.delete_n, cloud, !busy && state.account != null, true, { confirming = true }) {
                Thumbnail(model, it, favorite = state.session.isFavorite(it)) { if (!busy) model.restore(it) }
            }
            section(R.string.review_trash_phone, R.string.delete_n, phone, !busy, true, {
                val batch = phone.take(PHONE_BATCH)
                asked = { model.phoneTrashed(batch) }
                ask.launch(IntentSenderRequest.Builder(model.phoneTrashRequest(batch)).build())
            }) { Thumbnail(model, it, favorite = state.session.isFavorite(it)) { model.restore(it) } }
            section(R.string.review_moves, R.string.move_n, staged.moves.keys.toList(), !busy, false, {
                val batch = staged.moves.entries.take(PHONE_BATCH).associate { it.toPair() }
                asked = { model.movePhoneFiles(batch) }
                ask.launch(IntentSenderRequest.Builder(model.phoneMoveRequest(batch.keys.toList())).build())
            }) { Thumbnail(model, it, label = PhoneMedia.folderName(staged.moves.getValue(it))) { model.keepInPlace(it) } }
        }
    }
    if (confirming) {
        val trashBin by produceState<Boolean?>(null) { value = model.hasTrashBin() }
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.confirm_delete_title, cloud.size)) },
            text = {
                when (trashBin) {
                    null -> Text(stringResource(R.string.checking))
                    true -> Text(stringResource(R.string.confirm_trashbin) + " " + stringResource(R.string.confirm_space, totalSize(cloud)))
                    false -> Text(stringResource(R.string.confirm_permanent))
                }
            },
            confirmButton = {
                QuietButton(stringResource(R.string.delete), { confirming = false; model.deleteFromCloud(cloud) }, enabled = trashBin != null, danger = true)
            },
            dismissButton = { QuietButton(stringResource(R.string.cancel), { confirming = false }) },
        )
    }
}

private fun LazyGridScope.section(
    title: Int, button: Int, entries: List<MediaEntry>, enabled: Boolean, danger: Boolean, onClick: () -> Unit, cell: @Composable (MediaEntry) -> Unit,
) {
    if (entries.isEmpty()) return
    item(key = title, span = { GridItemSpan(maxLineSpan) }) {
        // On glass, because the bronze line may pass right behind the words. The button is a sheet of its own.
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f).heightIn(min = 48.dp).glass().padding(12.dp, 6.dp), Arrangement.Center) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                if (danger) Text(totalSize(entries), style = MaterialTheme.typography.bodySmall, color = Fold.Quiet)
            }
            SecondaryButton(stringResource(button, entries.size), onClick, enabled = enabled, danger = danger)
        }
    }
    items(entries, key = { "$title-${it.id}" }) { cell(it) }
}

@Composable
private fun Thumbnail(model: MainViewModel, entry: MediaEntry, label: String? = null, selected: Boolean = false, favorite: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = Fold.Corner
    Box(
        Modifier.aspectRatio(1f).clip(shape).background(colors.surfaceContainerHigh).focusLine(INSIDE).clickable(onClick = onClick),
    ) {
        AsyncImage(model.preview(entry, MainViewModel.THUMBNAIL), entry.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (entry.isVideo) Icon(painterResource(R.drawable.ic_play), null, Modifier.align(Alignment.TopEnd).padding(4.dp))
        if (favorite) Heart()
        if (selected) Picked()
        if (label != null) {
            Text(
                label, Modifier.align(Alignment.BottomStart).fillMaxWidth().background(colors.background.copy(alpha = 0.7f)).padding(4.dp),
                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun AlbumsScreen(model: MainViewModel, state: UiState, onOpen: (Album) -> Unit) {
    var naming by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Album?>(null) }
    var deleting by remember { mutableStateOf<Album?>(null) }
    Column(Modifier.fillMaxSize()) {
        BackBar(stringResource(R.string.albums)) {
            if (state.hasAlbums) {
                IconButton({ naming = true }) { Icon(painterResource(R.drawable.ic_add), stringResource(R.string.new_album)) }
            }
        }
        if (!state.hasAlbums) return@Column Notice(stringResource(R.string.no_albums_app))
        if (state.loading && state.albums.isEmpty()) return@Column Notice(stringResource(R.string.loading)) { CircularProgressIndicator() }
        var search by rememberSaveable { mutableStateOf("") }
        SearchField(state.albums, search) { search = it }
        val grid = rememberLazyGridState()
        // Not while searching: that shows only some of the albums.
        if (search.isEmpty()) {
            KeepPlace(model, AlbumList.PAGE, state.albums, first = { grid.firstVisibleItemIndex }, scrolling = { grid.isScrollInProgress }) { grid.requestScrollToItem(it) }
        }
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp),
            state = grid,
            contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 12.dp + LocalPlace.current.room),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(state.albums.matching(search), key = Album::id) { album ->
                var menu by remember { mutableStateOf(false) }
                // On glass, because the bronze line may pass right behind the name.
                Column(Modifier.glass().clip(Fold.Corner).focusLine(INSIDE).clickable { onOpen(album) }) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(1f).clip(Fold.Corner).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_album), null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        AsyncImage(model.cover(album), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(8.dp)) {
                            Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val size = state.session.members[album.id]?.size ?: album.count
                            val count = pluralStringResource(R.plurals.count_photos, size, size)
                            Text(
                                if (album.isShared) "$count, ${stringResource(R.string.shared)}" else count,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Box {
                            IconButton({ menu = true }) { Icon(painterResource(R.drawable.ic_more), stringResource(R.string.album_options, album.name)) }
                            DropdownMenu(menu, { menu = false }) {
                                val hidden = album.id in state.hidden
                                DropdownMenuItem(
                                    { Text(stringResource(if (hidden) R.string.bar_show else R.string.bar_hide)) },
                                    { menu = false; model.setInBar(listOf(album.id), hidden) },
                                )
                                if (!album.isShared) {
                                    DropdownMenuItem({ Text(stringResource(R.string.rename)) }, { menu = false; renaming = album })
                                    DropdownMenuItem({ Text(stringResource(R.string.delete_album)) }, { menu = false; deleting = album })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (naming) NameDialog(stringResource(R.string.new_album), "", stringResource(R.string.create), { naming = false }) { model.createAlbum(it, emptyList()) }
    renaming?.let { album ->
        NameDialog(stringResource(R.string.rename), album.name, stringResource(R.string.rename), { renaming = null }) { model.renameAlbum(album, it) }
    }
    deleting?.let { album ->
        ConfirmDialog(stringResource(R.string.delete_album_message, album.name), stringResource(R.string.delete_album), { deleting = null }) { model.deleteAlbum(album) }
    }
}

@Composable
fun AlbumScreen(model: MainViewModel, album: Album, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf<List<MediaEntry>?>(null) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(album.id) { files = model.albumFiles(album) }
    Column(Modifier.fillMaxSize()) {
        BackBar(album.name, onBack)
        val shown = files ?: return@Column Notice(stringResource(R.string.loading)) { CircularProgressIndicator() }
        if (shown.isEmpty()) return@Column Notice(stringResource(R.string.album_empty))
        if (selected.isEmpty()) {
            Text(stringResource(R.string.select_hint), Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp), Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 12.dp + LocalPlace.current.room),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(shown, key = MediaEntry::id) { file ->
                Thumbnail(model, file, selected = file.id in selected) { selected = if (file.id in selected) selected - file.id else selected + file.id }
            }
        }
        if (selected.isNotEmpty()) {
            PrimaryButton(
                stringResource(R.string.remove_from_album, selected.size),
                {
                    busy = true
                    scope.launch {
                        model.removeFromAlbum(album, shown.filter { it.id in selected })
                        files = model.albumFiles(album)
                        selected = emptySet()
                        busy = false
                    }
                },
                Modifier.fillMaxWidth().padding(12.dp).padding(bottom = LocalPlace.current.room), enabled = !busy,
            )
        }
    }
}

@Composable
fun SettingsScreen(model: MainViewModel, state: UiState, onFolder: () -> Unit, onBack: () -> Unit) {
    var leaving by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        BackBar(stringResource(R.string.settings))
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(12.dp).padding(bottom = LocalPlace.current.room).widthIn(max = 640.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.fillMaxWidth().glass()) {
                Column(Modifier.fillMaxWidth().focusLine(INSIDE).clickable(onClick = onFolder).padding(16.dp)) {
                    Text("${stringResource(R.string.setting_folder)} (${stringResource(state.source.label)})")
                    Text(if (state.folder == "/") stringResource(R.string.whole_cloud) else state.folder, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Hairline()
                ToggleRow(stringResource(R.string.setting_advance), state.advance, model::setAdvance)
                Hairline()
                LockRow(model, state.lock)
                Hairline()
                state.account?.let { account ->
                    Column(Modifier.fillMaxWidth().focusLine(INSIDE).clickable { leaving = true }.padding(16.dp)) {
                        Text(stringResource(R.string.sign_out))
                        Text(account.displayName, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Hairline()
                }
                Text(
                    stringResource(R.string.about, BuildConfig.VERSION_NAME), Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LookSettings()
        }
    }
    if (leaving) {
        ConfirmDialog(stringResource(R.string.sign_out_message, state.account?.displayName.orEmpty()), stringResource(R.string.sign_out), { leaving = false }) {
            onBack()
            model.signOut()
        }
    }
}

/** Walks the server's folders, or lists the phone's folders that hold photos. */
@Composable
fun FolderScreen(model: MainViewModel, state: UiState, onDone: () -> Unit) {
    val onCloud = state.source == Source.CLOUD
    var folder by rememberSaveable { mutableStateOf(if (onCloud) state.folder else "/") }
    var children by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(folder) {
        children = null
        children = if (onCloud) model.cloudFolders(folder) else model.phoneFolders()
    }
    val whole = stringResource(R.string.whole_cloud)
    Column(Modifier.fillMaxSize()) {
        BackBar(if (folder == "/") whole else folder.substringAfterLast('/'), {
            if (folder == "/") onDone() else folder = folder.substringBeforeLast('/').ifEmpty { "/" }
        })
        val shown = children
        Box(Modifier.weight(1f)) {
            when {
                shown == null -> Notice(stringResource(R.string.loading)) { CircularProgressIndicator() }
                shown.isEmpty() -> Notice(stringResource(R.string.no_subfolders))
                else -> LazyColumn(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp).widthIn(max = 640.dp).glass()) {
                    items(shown) { child ->
                        Row(
                            Modifier.fillMaxWidth().focusLine(INSIDE).clickable {
                                if (onCloud) {
                                    folder = folder.trimEnd('/') + "/" + child
                                } else {
                                    model.chooseFolder(child)
                                    onDone()
                                }
                            }.padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Icon(painterResource(R.drawable.ic_folder), null, tint = Fold.Sand)
                            Text(child)
                        }
                        Hairline()
                    }
                }
            }
        }
        PrimaryButton(
            if (folder == "/") whole else stringResource(R.string.choose_folder), { model.chooseFolder(folder); onDone() },
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(12.dp).padding(bottom = LocalPlace.current.room),
        )
    }
}

@Composable
fun NameDialog(title: String, initial: String, action: String, onClose: () -> Unit, onName: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.album_name)) }, singleLine = true, colors = fieldColours()) },
        confirmButton = {
            QuietButton(action, { onClose(); onName(name) }, enabled = NextcloudClient.isValidAlbumName(name.trim()) && name.trim() != initial)
        },
        dismissButton = { QuietButton(stringResource(R.string.cancel), onClose) },
    )
}

@Composable
private fun ConfirmDialog(message: String, action: String, onClose: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    text = { Text(message) },
    confirmButton = { QuietButton(action, { onClose(); onConfirm() }, danger = true) },
    dismissButton = { QuietButton(stringResource(R.string.cancel), onClose) },
)
