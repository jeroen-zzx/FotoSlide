package io.github.jeroenzzx.fotoslide.ui

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.R
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The server makes previews in steps of 4x, so this is its largest one below full size. */
const val PREVIEW_PX = 1024
private const val FLY_MS = 180

/** Lifting a photo this far trashes it, on any screen size. */
private val TRASH_DISTANCE = 72.dp
/** Per second. A flick this fast trashes the photo however short it is. */
private val TRASH_FLICK = 400.dp

/** How much heavier a photo pulls down than up, so it doesn't go there by accident. */
private const val DOWNWARD = 0.6f

/** One photo or video. Swiping it up trashes it, and pulling it down makes it a favourite or no longer; two fingers or a double tap zoom in. */
@Composable
fun MediaPage(model: MainViewModel, entry: MediaEntry, isCurrent: Boolean, isFavorite: Boolean, onZoom: (Boolean) -> Unit, onFavorite: () -> Unit, onTrash: () -> Unit) {
    val scope = rememberCoroutineScope()
    // Follows the finger directly. Only drawing reads it, so dragging recomposes nothing.
    var lift by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<Job?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val lifted by remember { derivedStateOf { lift < 0f } }
    val pulled by remember { derivedStateOf { lift > 0f } }
    val zoom = remember { Zoom() }
    val distance = with(LocalDensity.current) { TRASH_DISTANCE.toPx() }
    val flick = with(LocalDensity.current) { TRASH_FLICK.toPx() }
    val trash by rememberUpdatedState(onTrash)
    val favorite by rememberUpdatedState(onFavorite)
    val zoomChanged by rememberUpdatedState(onZoom)
    val current by rememberUpdatedState(isCurrent)

    LaunchedEffect(isCurrent) {
        if (!isCurrent) zoom.reset()
    }

    Box(
        Modifier.fillMaxSize().clipToBounds().onSizeChanged { zoom.size = it }.draggable(
            state = rememberDraggableState { delta -> lift = (lift + if (lift > 0f) delta * DOWNWARD else delta).coerceAtMost(distance * 1.4f) },
            orientation = Orientation.Vertical,
            enabled = zoom.scale == 1f && !leaving,
            onDragStarted = { settling?.cancel() },
            onDragStopped = { velocity ->
                val goes = lift < 0f && velocity < flick && (-lift > distance || velocity < -flick)
                leaving = goes
                // Only by distance: a flick downwards is easily made while looking around.
                if (lift >= distance) favorite()
                // Not in the drag's own scope: that ends when dragging is switched off.
                settling = scope.launch {
                    if (goes) {
                        try {
                            animate(lift, -zoom.size.height.toFloat(), velocity.coerceAtMost(0f), tween(FLY_MS, easing = LinearOutSlowInEasing)) { value, _ -> lift = value }
                        } finally {
                            // Decided is decided, even if the animation is cut short.
                            trash()
                        }
                    } else {
                        animate(lift, 0f, if (lift > 0f) 0f else velocity) { value, _ -> lift = value }
                    }
                }
            },
        ),
    ) {
        if (lifted) TrashHint(Modifier.align(Alignment.BottomCenter)) { -lift / distance }
        if (pulled) HeartHint(isFavorite, Modifier.align(Alignment.TopCenter)) { lift / distance }
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { translationY = lift }
                .then(if (entry.isVideo) Modifier else remember(zoom) { zoom.gestures(onChange = { if (current) zoomChanged(zoom.scale > 1f) }) })
                .then(zoom.shown),
            contentAlignment = Alignment.Center,
        ) {
            var failed by remember { mutableStateOf(false) }
            var loaded by remember { mutableStateOf(false) }
            AsyncImage(
                model = model.preview(entry, PREVIEW_PX),
                contentDescription = entry.name,
                contentScale = ContentScale.Fit,
                onSuccess = { loaded = true },
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
            if (!loaded && !failed) CircularProgressIndicator()
            if (failed && !entry.isVideo) Text(stringResource(R.string.no_preview))
            ZoomedIn(model, entry, zoom)
            if (entry.isVideo) VideoPlayer(model, entry, isCurrent)
        }
    }
}

@Composable
private fun TrashHint(modifier: Modifier, strength: () -> Float) {
    val reached by remember { derivedStateOf { strength() >= 1f } }
    val color = MaterialTheme.colorScheme.error
    Column(
        modifier.padding(bottom = 32.dp).graphicsLayer { alpha = strength().coerceIn(0f, 1f) },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(56.dp).background(if (reached) color else MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_delete), null, tint = if (reached) MaterialTheme.colorScheme.onError else color)
        }
        Text(stringResource(R.string.release_to_delete), color = color)
    }
}

/** What letting go will do: a filled heart, or an empty one when it is a favourite already. */
@Composable
private fun HeartHint(isFavorite: Boolean, modifier: Modifier, strength: () -> Float) {
    val reached by remember { derivedStateOf { strength() >= 1f } }
    Box(
        modifier.padding(top = 8.dp).graphicsLayer { alpha = strength().coerceIn(0f, 1f) }.size(56.dp)
            .background(if (reached) Fold.Sand else MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(if (isFavorite) R.drawable.ic_heart else R.drawable.ic_heart_full),
            stringResource(if (isFavorite) R.string.favorite_remove else R.string.favorite_add), tint = if (reached) Fold.Obsidian else Fold.Sand,
        )
    }
}
