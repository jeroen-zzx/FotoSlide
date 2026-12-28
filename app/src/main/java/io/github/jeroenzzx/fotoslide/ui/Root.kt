package io.github.jeroenzzx.fotoslide.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.jeroenzzx.fotoslide.Fetching
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.R
import io.github.jeroenzzx.fotoslide.data.Source

/** The icon's colours on black, so photos keep the attention. */
private val Colors = darkColorScheme(
    primary = Color(0xFFE9A23B),
    onPrimary = Color(0xFF2B1B00),
    primaryContainer = Color(0xFF5C3F0C),
    onPrimaryContainer = Color(0xFFFFE3B8),
    secondary = Color(0xFF8CC7D4),
    background = Color.Black,
    surface = Color.Black,
    surfaceContainer = Color(0xFF14191B),
    surfaceContainerHigh = Color(0xFF1D2427),
    error = Color(0xFFFF7A6B),
    onError = Color(0xFF3A0500),
)

enum class Screen { SORT, REVIEW, ALBUMS, ALBUM, SETTINGS, FOLDER, SHOW, BAR }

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

    MaterialTheme(colorScheme = Colors) {
        HideFromRecents(state.lock)
        if (state.locked) {
            LockScreen(model)
            return@MaterialTheme
        }
        state.fetching?.let { FetchingDialog(it, model::cancelShare) }
        Surface(Modifier.fillMaxSize()) {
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
                when {
                    signedOut && screen != Screen.REVIEW -> SignInScreen(model, state.signIn)
                    screen == Screen.REVIEW -> ReviewScreen(model, state) { screen = Screen.SORT }
                    screen == Screen.ALBUMS || (screen == Screen.ALBUM && album == null) ->
                        AlbumsScreen(model, state, onBack = { screen = Screen.SORT }) { albumId = it.id; screen = Screen.ALBUM }
                    screen == Screen.ALBUM && album != null -> AlbumScreen(model, album) { screen = Screen.ALBUMS }
                    screen == Screen.SETTINGS -> SettingsScreen(model, state, onFolder = { screen = Screen.FOLDER }) { screen = Screen.SORT }
                    screen == Screen.SHOW -> ShowScreen(model, state) { screen = Screen.SORT }
                    screen == Screen.BAR -> BarScreen(model, state) { screen = Screen.SORT }
                    screen == Screen.FOLDER -> FolderScreen(model, state) { screen = Screen.SETTINGS }
                    else -> SortScreen(model, state) { screen = it }
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
            }
        }
    }
}

@Composable
private fun FetchingDialog(fetching: Fetching, onCancel: () -> Unit) = AlertDialog(
    onDismissRequest = onCancel,
    // A stray tap beside it shouldn't throw away half a video.
    properties = DialogProperties(dismissOnClickOutside = false),
    confirmButton = { TextButton(onCancel) { Text(stringResource(R.string.cancel)) } },
    title = { Text(stringResource(R.string.share_fetching)) },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (fetching.total > 1) Text(stringResource(R.string.position, fetching.done + 1, fetching.total))
            // Android cuts an app's connections off soon after it leaves the screen.
            Text(stringResource(R.string.share_stay))
            if (fetching.percent == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator({ fetching.percent / 100f }, Modifier.fillMaxWidth())
        }
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) = TopAppBar(
    title = { Text(title) },
    navigationIcon = {
        IconButton(onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
    },
    actions = { actions() },
)
