package io.github.jeroenzzx.fotoslide.ui

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.R
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The server makes previews in steps of 4x, so this is its largest one below full size. */
private const val PREVIEW_PX = 1024
/** Enough detail for zooming in, without loading a whole 200-megapixel photo into memory. */
private const val ZOOM_PX = 4096
private const val MAX_ZOOM = 6f
private const val TRASH_FRACTION = 0.2f

/** One photo or video. Swiping it up trashes it; two fingers or a double tap zoom in. */
@Composable
fun MediaPage(model: MainViewModel, entry: MediaEntry, isCurrent: Boolean, onZoom: (Boolean) -> Unit, onTrash: () -> Unit) {
    val scope = rememberCoroutineScope()
    val lift = remember { Animatable(0f) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val fling = with(LocalDensity.current) { 1200.dp.toPx() }
    val zoomChanged by rememberUpdatedState(onZoom)
    val current by rememberUpdatedState(isCurrent)

    fun zoomTo(newScale: Float, newPan: Offset) {
        scale = newScale.coerceIn(1f, MAX_ZOOM)
        val room = Offset(size.width * (scale - 1) / 2, size.height * (scale - 1) / 2)
        pan = Offset(newPan.x.coerceIn(-room.x, room.x), newPan.y.coerceIn(-room.y, room.y))
        if (current) zoomChanged(scale > 1f)
    }
    LaunchedEffect(isCurrent) { if (!isCurrent) zoomTo(1f, Offset.Zero) }

    Box(
        Modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }.draggable(
            state = rememberDraggableState { delta -> scope.launch { lift.snapTo((lift.value + delta).coerceAtMost(0f)) } },
            orientation = Orientation.Vertical,
            enabled = scale == 1f,
            onDragStopped = { velocity ->
                val far = -lift.value > size.height * TRASH_FRACTION
                val fast = velocity < -fling && lift.value < 0f
                if (far || fast) {
                    lift.animateTo(-size.height.toFloat())
                    onTrash()
                } else {
                    lift.animateTo(0f)
                }
            },
        ),
    ) {
        if (lift.value < 0f) TrashHint(Modifier.align(Alignment.BottomCenter), -lift.value / (size.height * TRASH_FRACTION).coerceAtLeast(1f))
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { translationY = lift.value }
                .then(
                    if (entry.isVideo) Modifier else Modifier
                        .pointerInput(Unit) {
                            detectTapGestures(onDoubleTap = { zoomTo(if (scale > 1f) 1f else 2.5f, Offset.Zero) })
                        }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    // One finger on an unzoomed photo is left to the swipes.
                                    if (event.changes.count { it.pressed } > 1 || scale > 1f) {
                                        zoomTo(scale * event.calculateZoom(), pan + event.calculatePan())
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        },
                )
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = pan.x
                    translationY = pan.y
                },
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
            if (scale > 1.2f && !entry.isVideo) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current).data(model.original(entry)).size(ZOOM_PX).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (entry.isVideo) Video(model, entry, isCurrent)
        }
    }
}

@Composable
private fun TrashHint(modifier: Modifier, strength: Float) {
    val reached = strength >= 1f
    val color = MaterialTheme.colorScheme.error
    Column(
        modifier.padding(bottom = 32.dp).graphicsLayer { alpha = strength.coerceIn(0f, 1f) },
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

/** A play button, then the video itself, streamed. Tapping pauses it; leaving the page stops it. */
@OptIn(UnstableApi::class)
@Composable
private fun Video(model: MainViewModel, entry: MediaEntry, isCurrent: Boolean) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(isCurrent) { if (!isCurrent) started = false }
    if (!started) {
        FilledIconButton({ started = true }, Modifier.size(72.dp)) {
            Icon(painterResource(R.drawable.ic_play), stringResource(R.string.play), Modifier.size(40.dp))
        }
        return
    }
    val context = LocalContext.current
    val player = remember {
        val sources = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(model.videoCalls()))
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(sources)).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            model.original(entry)?.let { setMediaItem(MediaItem.fromUri(it)) }
            prepare()
            play()
        }
    }
    var ratio by remember { mutableFloatStateOf(0f) }
    var playing by remember { mutableStateOf(true) }
    var waiting by remember { mutableStateOf(true) }
    var position by remember { mutableFloatStateOf(0f) }
    DisposableEffect(player) {
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.height > 0) ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                playing = playWhenReady
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                waiting = playbackState == Player.STATE_BUFFERING
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                started = false
                model.show(io.github.jeroenzzx.fotoslide.Message(R.string.error_other))
            }
        })
        onDispose { player.release() }
    }
    LifecycleResumeEffect(player) { onPauseOrDispose { player.pause() } }
    LaunchedEffect(player) {
        while (true) {
            if (player.duration != C.TIME_UNSET && player.duration > 0) position = player.currentPosition.toFloat() / player.duration
            delay(200)
        }
    }
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .pointerInput(player) { detectTapGestures { if (player.playWhenReady) player.pause() else player.play() } },
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { TextureView(it).also(player::setVideoTextureView) },
            modifier = if (ratio > 0f) Modifier.aspectRatio(ratio) else Modifier.fillMaxSize(),
        )
        if (waiting) CircularProgressIndicator()
        if (!playing) Icon(painterResource(R.drawable.ic_play), stringResource(R.string.play), Modifier.size(72.dp))
        LinearProgressIndicator({ position }, Modifier.align(Alignment.BottomCenter).fillMaxWidth())
    }
}
