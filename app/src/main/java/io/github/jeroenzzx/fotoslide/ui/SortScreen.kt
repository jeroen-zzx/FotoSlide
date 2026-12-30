package io.github.jeroenzzx.fotoslide.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.Message
import io.github.jeroenzzx.fotoslide.R
import io.github.jeroenzzx.fotoslide.UiState
import io.github.jeroenzzx.fotoslide.data.Album
import io.github.jeroenzzx.fotoslide.data.Kind
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.PhoneMedia
import io.github.jeroenzzx.fotoslide.data.Source
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

private val photoPermissions = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun Context.maySeePhotos() = photoPermissions.any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

@Composable
fun SortScreen(model: MainViewModel, state: UiState, nav: Nav, open: (Screen) -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.maySeePhotos()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = context.maySeePhotos()
        if (allowed) model.load()
    }
    val scope = rememberCoroutineScope()
    // Photos sorted while on screen: they stay until the user moves on, so they can go in a second
    // album or be taken out again.
    var kept by remember(state.listing) { mutableStateOf(emptySet<String>()) }
    val blurry by model.blur.found.collectAsStateWithLifecycle()
    fun shown(kept: Set<String>) = state.filter.of(state.session.remaining(state.show, kept), blurry, kept)
    val photos = remember(state.session, state.show, state.filter, blurry, state.grid, kept) { shown(if (state.grid) emptySet() else kept) }
    val latest by rememberUpdatedState(photos)
    val pager = key(state.listing) { rememberPagerState { latest.size } }
    // Back to where the user was, also after another screen. The list comes in parts, and until the
    // photo is among them, or all of them are there, its place isn't known.
    val target = remember(state.listing) { state.place }
    var placed by remember(state.listing) { mutableStateOf(false) }
    val seeking = !placed && target != null && (state.loading || photos.isNotEmpty())
    // While looking for the place there is no photo in view, so none to sort or share either.
    val entry = if (seeking) null else photos.getOrNull(pager.currentPage)
    var zoomed by remember(state.listing) { mutableStateOf(false) }
    var restored by remember(state.listing) { mutableStateOf<String?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var jumping by rememberSaveable { mutableStateOf(false) }
    var about by remember(state.listing) { mutableStateOf<MediaEntry?>(null) }
    val gridState = key(state.listing) { rememberLazyGridState() }
    var picked by rememberSaveable(state.listing, stateSaver = pickedSaver) { mutableStateOf(emptySet()) }
    // A photo that left the grid is no longer selected.
    val selection = remember(photos, picked) { photos.filter { it.id in picked } }
    BackHandler(selection.isNotEmpty()) { picked = emptySet() }

    // Whether to offer the way back to the newest one; until the user moves on.
    var resumed by remember(state.listing) { mutableStateOf(false) }
    val isPlaced by rememberUpdatedState(placed)
    LaunchedEffect(photos, state.loading, placed) {
        if (placed || photos.isEmpty()) return@LaunchedEffect
        // Without a place it starts at the newest one, and stays there while newer ones come in.
        val index = if (target == null) 0 else target.exactIn(photos) ?: if (state.loading) return@LaunchedEffect else target.nearestIn(photos)
        // Requests, because neither has to be on screen yet.
        pager.requestScrollToPage(index)
        gridState.requestScrollToItem(index)
        if (target != null || !state.loading) {
            placed = true
            resumed = index > 0
        }
    }
    LaunchedEffect(pager, gridState) {
        merge(pager.interactionSource.interactions, gridState.interactionSource.interactions).filterIsInstance<DragInteraction.Start>().collect {
            placed = true
            resumed = false
        }
    }
    val place by rememberUpdatedState(state.place)
    LaunchedEffect(gridState, state.grid) {
        if (!state.grid) return@LaunchedEffect
        snapshotFlow { gridState.firstVisibleItemIndex.takeIf { isPlaced && !gridState.isScrollInProgress } }.filterNotNull().collect { first ->
            // Still in view: then it is a better place than the start of its row.
            val seen = gridState.layoutInfo.visibleItemsInfo.any { it.key == place?.id }
            if (!seen || first == 0) latest.getOrNull(first)?.let { model.reached(it, isNewest = first == 0) }
        }
    }
    // The photo in view rather than the page: when one is sorted or deleted, the next takes its page.
    LaunchedEffect(pager, state.grid) {
        if (state.grid) return@LaunchedEffect
        snapshotFlow { pager.settledPage.takeIf { isPlaced }?.let { page -> latest.getOrNull(page)?.let { it to (page == 0) } } }
            .filterNotNull().collect { (shown, isNewest) -> model.reached(shown, isNewest) }
    }

    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { page ->
            val current = latest.getOrNull(page) ?: return@collect
            kept = kept intersect setOf(current.id)
        }
    }

    fun undo() {
        restored = model.undo()?.id
        if (state.grid) picked = emptySet()
    }
    // Waits until the pager has the list with the photo back in it: before that, its page number
    // would still be the one of another photo.
    LaunchedEffect(restored, photos, state.grid) {
        // In the grid a photo that comes back is simply there again.
        if (state.grid) return@LaunchedEffect Unit.also { restored = null }
        val index = photos.indexOfFirst { it.id == restored }
        if (index >= 0) {
            pager.scrollToPage(index)
            restored = null
        }
    }

    fun sort(album: Album) {
        if (state.grid) {
            if (selection.isEmpty()) return model.show(Message(R.string.select_first))
            model.toggleAll(selection, album.id)
            picked = emptySet()
            return
        }
        val photo = entry ?: return
        val page = pager.currentPage
        kept = kept + photo.id
        if (!model.toggle(photo, album.id) || !state.advance) return
        // After the last photo there is none to move on to, so it just goes.
        if (page < photos.lastIndex) scope.launch { pager.animateScrollToPage(page + 1) } else kept = kept - photo.id
    }

    // On the phone Android asks first.
    var asked by remember { mutableStateOf<() -> Unit>({}) }
    val askFavorite = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) asked()
        asked = {}
    }
    fun favorite(entries: List<MediaEntry>) {
        val on = !entries.all(state.session::isFavorite)
        if (!state.grid) kept = kept + entries.map(MediaEntry::id)
        if (state.source == Source.CLOUD) return model.favorite(entries, on)
        asked = { model.phoneFavorited(entries, on) }
        askFavorite.launch(IntentSenderRequest.Builder(model.phoneFavoriteRequest(entries, on)).build())
    }

    val insideIds = remember(state.session, state.grid, entry, selection) {
        when {
            !state.grid -> entry?.let(state.session::albumsOf).orEmpty()
            selection.isEmpty() -> emptySet()
            // Only the albums that hold the whole selection.
            else -> selection.map(state.session::albumsOf).reduce { all, one -> all intersect one }
        }
    }
    val inside = state.albums.filter { it.id in insideIds }.joinToString { it.name }
    val bar = state.albums.filter { it.id !in state.hidden }
    val allowedHere = state.source == Source.CLOUD || allowed
    val barList = rememberLazyListState()
    val barGrid = rememberLazyGridState()
    val wide = isWide()
    KeepPlace(
        model, AlbumList.BAR, bar, header = if (wide) 3 else 2, key = wide,
        first = { if (wide) barList.firstVisibleItemIndex else barGrid.firstVisibleItemIndex },
        scrolling = { barList.isScrollInProgress || barGrid.isScrollInProgress },
        jump = { if (wide) barList.requestScrollToItem(it) else barGrid.requestScrollToItem(it) },
    )
    val albums: @Composable ColumnScope.() -> Unit = {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), barList, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item { NewAlbum(Modifier.fillMaxWidth(), state.hasAlbums) { naming = true } }
            if (state.albums.isNotEmpty()) item { ChooseAlbums(Modifier.fillMaxWidth()) { open(Screen.BAR) } }
            item { Hairline() }
            items(bar, key = Album::id) { AlbumButton(model, it, it.id in insideIds, Modifier.fillMaxWidth()) { sort(it) } }
        }
    }
    Shell(nav, albums.takeIf { allowedHere }) { Column(Modifier.fillMaxSize().padding(bottom = LocalPlace.current.room)) {
        if (selection.isEmpty()) {
            TopRow(model, state, open, ::undo) {
                if (!state.grid) {
                    val index = shown(emptySet()).indexOfFirst { it.id == entry?.id }
                    if (index >= 0) scope.launch { gridState.scrollToItem(index) }
                } else restored = state.place?.id
                kept = emptySet()
                model.setGrid(!state.grid)
            }
        } else {
            SelectionRow(
                selection, selection.all(state.session::isFavorite), { picked = emptySet() }, { picked = photos.mapTo(HashSet(), MediaEntry::id) }, { favorite(selection) }, { model.share(selection) }) {
                model.trashAll(selection)
                picked = emptySet()
            }
        }
        if (state.saving > 0) {
            Text(
                pluralStringResource(R.plurals.saving, state.saving, state.saving), Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.filter.kind == Kind.BLURRY && photos.isNotEmpty()) Looking(model)
        if (!allowedHere) {
            Notice(stringResource(R.string.allow_photos)) {
                PrimaryButton(stringResource(R.string.allow), { ask.launch(photoPermissions) })
            }
            return@Column
        }
        Column(Modifier.weight(1f)) {
            // Unfolded there is room between the photo and the glass beside it.
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = if (LocalPlace.current.wide) 14.dp else 0.dp)) {
                when {
                    seeking -> Notice(stringResource(R.string.finding_place)) {
                        CircularProgressIndicator()
                        QuietButton(stringResource(R.string.start_newest), { placed = true })
                    }
                    state.grid && photos.isNotEmpty() -> PhotoGrid(model, photos, picked, state.session::isFavorite, gridState, { picked = it }) { opened ->
                        restored = opened.id
                        model.setGrid(false)
                    }
                    !state.grid && photos.isNotEmpty() -> HorizontalPager(
                        state = pager,
                        key = { latest.getOrNull(it)?.id ?: it },
                        beyondViewportPageCount = 1,
                        userScrollEnabled = !zoomed,
                        pageSpacing = 12.dp,
                    ) { page ->
                        val photo = latest.getOrNull(page) ?: return@HorizontalPager
                        MediaPage(model, photo, page == pager.currentPage, state.session.isFavorite(photo), { zoomed = it }, { favorite(listOf(photo)) }) { model.trash(photo) }
                    }
                    state.loading -> Notice(stringResource(R.string.loading)) { CircularProgressIndicator() }
                    state.filter.kind == Kind.BLURRY -> NoneBlurry(model) { open(Screen.SHOW) }
                    else -> Notice(stringResource(R.string.nothing_left), stringResource(R.string.nothing_left_hint)) {
                        PrimaryButton(stringResource(R.string.show_title), { open(Screen.SHOW) })
                    }
                }
                if (resumed && photos.isNotEmpty()) {
                    SecondaryButton(
                        stringResource(R.string.to_newest),
                        {
                            resumed = false
                            scope.launch { if (state.grid) gridState.scrollToItem(0) else pager.scrollToPage(0) }
                        },
                        Modifier.align(Alignment.TopCenter).padding(8.dp),
                    )
                }
            }
            if (seeking) Unit
            else if (state.grid) GridCaption(photos, gridState, state.loading, state.filter.largestFirst) { jumping = true }
            else if (entry != null) Caption(
                entry, pager.currentPage, photos.size, state.loading, state.filter.largestFirst, inside, state.session.isFavorite(entry),
                { about = entry }, { favorite(listOf(entry)) }, { model.share(listOf(entry)) },
            ) { jumping = true }
        }
        // Unfolded the albums are in the column on the left, and without a selection the grid gets the room.
        if (LocalPlace.current.wide || (state.grid && selection.isEmpty())) return@Column
        LazyHorizontalGrid(
            GridCells.Fixed(2),
            Modifier.fillMaxWidth().height(128.dp).glass(0.dp),
            barGrid,
            contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item { NewAlbum(Modifier.width(164.dp), state.hasAlbums) { naming = true } }
            if (state.albums.isNotEmpty()) item { ChooseAlbums(Modifier.width(164.dp)) { open(Screen.BAR) } }
            items(bar, key = Album::id) { AlbumButton(model, it, it.id in insideIds, Modifier.width(164.dp)) { sort(it) } }
        }
    } }
    if (jumping) MonthDialog(photos, state.loading, { jumping = false }) { index ->
        jumping = false
        scope.launch { if (state.grid) gridState.scrollToItem(index) else pager.scrollToPage(index) }
    }
    about?.let { InfoDialog(model, it, inside) { about = null } }
    if (naming) NameDialog(stringResource(R.string.new_album), "", stringResource(R.string.create), { naming = false }) {
        if (!state.grid && entry != null) kept = kept + entry.id
        model.createAlbum(it, if (state.grid) selection else listOfNotNull(entry))
        picked = emptySet()
    }
}

@Composable
private fun TopRow(model: MainViewModel, state: UiState, open: (Screen) -> Unit, undo: () -> Unit, switchView: () -> Unit) {
    Strip {
        Column(
            Modifier.weight(1f).clip(Fold.Corner).focusLine(INSIDE).clickable { open(Screen.SHOW) }.padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            val source = stringResource(state.source.label)
            Text(if (state.filter.largestFirst) "$source · ${stringResource(R.string.order_largest)}" else source, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                state.show.label(state.albums) + (if (state.filter.kind == Kind.ALL) "" else " · " + stringResource(state.filter.kind.label)) + " ▾", style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
            )
        }
        IconButton(switchView) {
            Icon(
                painterResource(if (state.grid) R.drawable.ic_swipe else R.drawable.ic_grid),
                stringResource(if (state.grid) R.string.view_swipe else R.string.view_grid),
            )
        }
        IconButton(undo, enabled = state.session.steps.isNotEmpty()) {
            Icon(painterResource(R.drawable.ic_undo), stringResource(R.string.undo))
        }
        IconButton({ model.load(everything = true) }) { Icon(painterResource(R.drawable.ic_refresh), stringResource(R.string.refresh)) }
    }
}

val Source.label: Int get() = if (this == Source.CLOUD) R.string.source_cloud else R.string.source_phone

val Kind.label: Int get() = when (this) {
    Kind.ALL -> R.string.kind_all
    Kind.VIDEOS -> R.string.kind_videos
    Kind.SCREENSHOTS -> R.string.kind_screenshots
    Kind.BLURRY -> R.string.kind_blurry
}

/** How far the search for blurred photos is, while what was found is there already. */
@Composable
private fun Looking(model: MainViewModel) {
    val progress by model.blur.progress.collectAsStateWithLifecycle()
    if (!progress.searching || progress.total == 0) return
    Column(Modifier.fillMaxWidth().padding(8.dp).glass().padding(12.dp, 8.dp), Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.blurry_looking, progress.done, progress.total), style = MaterialTheme.typography.bodySmall, color = Fold.Quiet)
        Gauge(progress.done.toFloat() / progress.total, height = 2.dp)
    }
}

@Composable
private fun NoneBlurry(model: MainViewModel, onChoose: () -> Unit) {
    val progress by model.blur.progress.collectAsStateWithLifecycle()
    if (progress.searching) {
        Notice(stringResource(R.string.blurry_looking, progress.done, progress.total), stringResource(R.string.blurry_first)) {
            Gauge(progress.done.toFloat() / progress.total.coerceAtLeast(1))
        }
    } else {
        val missed = progress.missed.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.blurry_missed, it, it) }
        Notice(stringResource(R.string.blurry_none), missed) { PrimaryButton(stringResource(R.string.show_title), onChoose) }
    }
}

@Composable
private fun Caption(
    entry: MediaEntry, page: Int, total: Int, loading: Boolean, bySize: Boolean, albums: String, isFavorite: Boolean,
    onInfo: () -> Unit, onFavorite: () -> Unit, onShare: () -> Unit, onDate: () -> Unit,
) = OnGlass {
    val style = MaterialTheme.typography.bodyMedium
    Column(Modifier.weight(1f)) {
        if (bySize) SizeAndDate(entry) else DateButton(entry, onDate)
        Row(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 6.dp)) {
            Text(stringResource(if (loading) R.string.position_loading else R.string.position, page + 1, total) + " · ", style = style, color = Fold.Quiet, maxLines = 1)
            // Always there, so the photo doesn't jump when it is put in an album. It also names albums that aren't in the bar.
            Text(
                albums.ifEmpty { if (entry.source == Source.CLOUD) stringResource(R.string.no_album) else PhoneMedia.folderName(entry.folder) },
                style = style, color = if (albums.isEmpty()) Fold.Quiet else Fold.Sand, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
    IconButton(onInfo) { Icon(painterResource(R.drawable.ic_info), stringResource(R.string.info)) }
    HeartButton(isFavorite, onFavorite)
    IconButton(onShare) { Icon(painterResource(R.drawable.ic_share), stringResource(R.string.share)) }
}

@Composable
private fun NewAlbum(modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    if (!enabled) return Text(stringResource(R.string.no_albums_app), modifier, style = MaterialTheme.typography.bodySmall)
    Row(
        modifier.height(52.dp).clip(Fold.Corner).focusLine(INSIDE).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(painterResource(R.drawable.ic_add), null, tint = Fold.Sand)
        Text(stringResource(R.string.new_album), color = Fold.Sand, maxLines = 1, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ChooseAlbums(modifier: Modifier, onClick: () -> Unit) = Row(
    modifier.height(52.dp).clip(Fold.Corner).focusLine(INSIDE).clickable(onClick = onClick).padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    Icon(painterResource(R.drawable.ic_album), null, tint = Fold.Sand)
    Text(stringResource(R.string.bar_choose), color = Fold.Sand, maxLines = 1, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun AlbumButton(model: MainViewModel, album: Album, inside: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val spoken = if (inside) stringResource(R.string.album_in, album.name) else album.name
    Row(
        modifier.height(52.dp).clip(Fold.Corner).focusLine(INSIDE)
            .clickable(onClick = onClick).semantics { contentDescription = spoken }.padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(40.dp).clip(Fold.Corner).background(Fold.Charcoal), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_album), null, Modifier.size(20.dp), tint = Fold.Quiet)
            AsyncImage(model.cover(album), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (inside) {
                // The cover stays recognisable under it.
                Box(Modifier.fillMaxSize().background(Fold.Obsidian.copy(alpha = 0.65f)), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_check), null, tint = Fold.Sand)
                }
            }
        }
        Text(
            album.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
            color = if (inside) Fold.Sand else Fold.Quiet,
        )
    }
}

@Composable
fun Notice(title: String, detail: String? = null, action: @Composable () -> Unit = {}) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(
            // On glass, because the bronze line may pass right behind the words.
            Modifier.widthIn(max = 400.dp).glass().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            if (detail != null) Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            action()
        }
    }
}
