package io.github.jeroenzzx.fotoslide.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.jeroenzzx.fotoslide.Fetching
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.R
import io.github.jeroenzzx.fotoslide.data.Source

enum class Screen { SORT, REVIEW, ALBUMS, ALBUM, SETTINGS, FOLDER, SHOW, BAR, DUPLICATES }

@Composable
fun FotoSlideUi(model: MainViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(Screen.SORT) }
    var albumId by rememberSaveable { mutableStateOf("") }
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message.argument?.let { resources.getString(message.text, it) } ?: resources.getString(message.text))
        model.messageShown()
    }

    val context = LocalContext.current
    // The state only comes in while the app is in view, and only then may it open the share sheet.
    LaunchedEffect(state.share, state.locked) {
        val share = state.share?.takeIf { !state.locked } ?: return@LaunchedEffect
        model.shareOpened()
        context.startActivity(share)
    }

    FoldTheme {
        HideFromRecents(state.lock)
        if (state.locked) {
            LockScreen(model)
            return@FoldTheme
        }
        state.fetching?.let { FetchingDialog(it, model::cancelShare) }
        Box(Modifier.fillMaxSize()) {
                BackHandler(enabled = screen != Screen.SORT) {
                    screen = when (screen) {
                        Screen.ALBUM -> Screen.ALBUMS
                        Screen.FOLDER -> Screen.SETTINGS
                        else -> Screen.SORT
                    }
                }
                val signedOut = state.source == Source.CLOUD && state.account == null
                val album = state.albums.firstOrNull { it.id == albumId }
                val waiting = state.session.staged.run { trash.size + moves.size }
                val places = buildList {
                    add(Screen.SORT to Tab(R.string.sort, R.drawable.ic_swipe, stringResource(R.string.sort)))
                    // On the phone an album is a folder, and those are managed elsewhere.
                    if (state.source == Source.CLOUD) add(Screen.ALBUMS to Tab(R.string.albums, R.drawable.ic_album, stringResource(R.string.albums)))
                    add(Screen.DUPLICATES to Tab(R.string.duplicates, R.drawable.ic_duplicates, stringResource(R.string.duplicates)))
                    add(Screen.REVIEW to Tab(R.string.review_title, R.drawable.ic_delete, stringResource(R.string.review, waiting), waiting))
                    add(Screen.SETTINGS to Tab(R.string.settings, R.drawable.ic_settings, stringResource(R.string.settings)))
                }
                val main = when (screen) {
                    Screen.ALBUM -> Screen.ALBUMS
                    Screen.FOLDER -> Screen.SETTINGS
                    Screen.SHOW, Screen.BAR -> Screen.SORT
                    else -> screen
                }
                val nav = Nav(places.map { it.second }, places.indexOfFirst { it.first == main }) { screen = places[it].first }
                if (signedOut && screen != Screen.REVIEW) Shell(null) { SignInScreen(model, state.signIn) }
                else if (screen == Screen.SORT) SortScreen(model, state, nav) { screen = it }
                else Shell(nav) { when {
                    screen == Screen.REVIEW -> ReviewScreen(model, state)
                    screen == Screen.DUPLICATES -> DuplicatesScreen(model, state) { screen = Screen.REVIEW }
                    screen == Screen.ALBUMS || (screen == Screen.ALBUM && album == null) ->
                        AlbumsScreen(model, state) { albumId = it.id; screen = Screen.ALBUM }
                    screen == Screen.ALBUM && album != null -> AlbumScreen(model, album) { screen = Screen.ALBUMS }
                    screen == Screen.SETTINGS -> SettingsScreen(model, state, onFolder = { screen = Screen.FOLDER }) { screen = Screen.SORT }
                    screen == Screen.SHOW -> ShowScreen(model, state) { screen = Screen.SORT }
                    screen == Screen.BAR -> BarScreen(model, state) { screen = Screen.SORT }
                    screen == Screen.FOLDER -> FolderScreen(model, state) { screen = Screen.SETTINGS }
                } }
                // Above the dock. Not glass, because it may float over some.
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 76.dp)) {
                    Text(it.visuals.message, Modifier.padding(horizontal = 16.dp).widthIn(max = 560.dp).background(Fold.Charcoal, Fold.Corner).border(1.dp, Fold.Rim, Fold.Corner).padding(16.dp))
                }
            }
    }
}

@Composable
private fun FetchingDialog(fetching: Fetching, onCancel: () -> Unit) = AlertDialog(
    onDismissRequest = onCancel,
    // A stray tap beside it shouldn't throw away half a video.
    properties = DialogProperties(dismissOnClickOutside = false),
    confirmButton = { QuietButton(stringResource(R.string.cancel), onCancel) },
    title = { Text(stringResource(R.string.share_fetching)) },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (fetching.total > 1) Text(stringResource(R.string.position, fetching.done + 1, fetching.total))
            // Android cuts an app's connections off soon after it leaves the screen.
            Text(stringResource(R.string.share_stay))
            if (fetching.percent == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else Gauge(fetching.percent / 100f)
        }
    },
)

/** The title of a screen, with the way back on those that aren't one of the main places. */
@Composable
fun BackBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) = Strip {
    if (onBack != null) IconButton(onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
    Text(
        title, Modifier.weight(1f).padding(start = if (onBack == null) 14.dp else 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.headlineMedium,
    )
    actions()
}
