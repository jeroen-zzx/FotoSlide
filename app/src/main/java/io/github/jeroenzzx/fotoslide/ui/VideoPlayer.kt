package io.github.jeroenzzx.fotoslide.ui

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.Message
import io.github.jeroenzzx.fotoslide.R
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.clock
import kotlinx.coroutines.delay

private const val SKIP_MS = 10_000L

/** A play button, then the video itself, streamed. Leaving the page stops it. */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(model: MainViewModel, entry: MediaEntry, isCurrent: Boolean) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(isCurrent) { if (!isCurrent) started = false }
    if (!started) {
        Box(
            Modifier.size(72.dp).glass(10.dp, clear = 0.75f, copperRim = true).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { started = true },
            Alignment.Center,
        ) { Icon(painterResource(R.drawable.ic_play), stringResource(R.string.play), Modifier.size(32.dp), Fold.Amber) }
        return
    }
    val context = LocalContext.current
    val player = remember {
        val sources = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(model.videoCalls()))
        // Most videos are only glanced at, so little is fetched ahead.
        val ahead = DefaultLoadControl.Builder().setBufferDurationsMs(10_000, 20_000, 1_000, 2_000).build()
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(sources)).setLoadControl(ahead).build().apply {
            // Other sound stops for the video, and pulling out the headphones pauses it.
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            setHandleAudioBecomingNoisy(true)
            repeatMode = Player.REPEAT_MODE_ONE
            model.original(entry)?.let { setMediaItem(MediaItem.fromUri(it)) }
            prepare()
            play()
        }
    }
    var ratio by remember { mutableFloatStateOf(0f) }
    var playing by remember { mutableStateOf(true) }
    var waiting by remember { mutableStateOf(true) }
    var visible by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    DisposableEffect(player) {
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.height > 0) ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            }

            override fun onRenderedFirstFrame() {
                visible = true
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                playing = playWhenReady
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                waiting = playbackState == Player.STATE_BUFFERING
            }

            override fun onPlayerError(error: PlaybackException) {
                started = false
                model.show(Message(R.string.error_other))
            }
        })
        onDispose { player.release() }
    }
    LifecycleResumeEffect(player) { onPauseOrDispose { player.pause() } }
    LaunchedEffect(player) {
        while (true) {
            if (player.duration != C.TIME_UNSET) duration = player.duration
            if (!dragging) position = player.currentPosition
            delay(200)
        }
    }
    fun toggle() = if (player.playWhenReady) player.pause() else player.play()
    fun seek(to: Long) {
        position = to.coerceIn(0, duration)
        player.seekTo(position)
    }
    val background = MaterialTheme.colorScheme.background
    // Until there is video to see, the still behind it stays in view.
    Column(Modifier.fillMaxSize().then(if (visible) Modifier.background(background) else Modifier)) {
        Box(
            Modifier.weight(1f).fillMaxWidth().pointerInput(player) { detectTapGestures { toggle() } },
            contentAlignment = Alignment.Center,
        ) {
            AndroidView(
                factory = { TextureView(it).also(player::setVideoTextureView) },
                update = { it.keepScreenOn = playing },
                modifier = if (ratio > 0f) Modifier.aspectRatio(ratio) else Modifier.fillMaxSize(),
            )
            if (waiting && !dragging) CircularProgressIndicator()
        }
        Controls(
            playing = playing,
            position = position,
            duration = duration,
            onToggle = ::toggle,
            onSkip = { seek(player.currentPosition + it) },
            onDrag = {
                if (!dragging) {
                    dragging = true
                    player.isScrubbingModeEnabled = true
                }
                seek(it)
            },
            onDragEnd = {
                player.isScrubbingModeEnabled = false
                seek(position)
                dragging = false
            },
            modifier = Modifier.align(Alignment.CenterHorizontally).background(background),
        )
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Controls(
    playing: Boolean,
    position: Long,
    duration: Long,
    onToggle: () -> Unit,
    onSkip: (Long) -> Unit,
    onDrag: (Long) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier,
) {
    val known = duration > 0
    val part = if (known) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val rail = remember { SliderState(value = part) }
    SideEffect { rail.value = part }
    val label = stringResource(R.string.video_position)
    Column(modifier.fillMaxWidth().widthIn(max = 640.dp).padding(horizontal = 24.dp)) {
        Slider(
            state = rail,
            onValueChange = { onDrag((it * duration).toLong()) },
            onValueChangeFinished = onDragEnd,
            enabled = known,
            modifier = Modifier.semantics {
                contentDescription = label
                stateDescription = clock(position)
            },
            thumb = { Box(Modifier.size(26.dp).turned { if (known) 1f else 0f }) },
            // A thin copper rail with a milled pin.
            track = {
                Box(Modifier.fillMaxWidth().height(8.dp).slot(4.dp)) {
                    if (part > 0f) Box(Modifier.fillMaxWidth(part).height(8.dp).copper(corner = 4.dp))
                }
            },
        )
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Time(position, Modifier.weight(1f), TextAlign.Start)
            IconButton({ onSkip(-SKIP_MS) }, enabled = known) { Icon(painterResource(R.drawable.ic_rewind), stringResource(R.string.back_10)) }
            IconButton(onToggle) {
                Icon(
                    painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                    stringResource(if (playing) R.string.pause else R.string.play),
                    Modifier.size(36.dp),
                )
            }
            IconButton({ onSkip(SKIP_MS) }, enabled = known) { Icon(painterResource(R.drawable.ic_forward), stringResource(R.string.forward_10)) }
            Time(duration, Modifier.weight(1f), TextAlign.End)
        }
    }
}

@Composable
private fun Time(millis: Long, modifier: Modifier, align: TextAlign) =
    Text(clock(millis), modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = align)
