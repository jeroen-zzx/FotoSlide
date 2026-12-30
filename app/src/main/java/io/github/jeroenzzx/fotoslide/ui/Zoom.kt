package io.github.jeroenzzx.fotoslide.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.data.MediaEntry

/** Enough detail for zooming in, without loading a whole 200-megapixel photo into memory. */
private const val ZOOM_PX = 4096
private const val MAX_ZOOM = 6f

/** How far a photo is zoomed in, and on which part. */
class Zoom {
    var size by mutableStateOf(IntSize.Zero)
    var scale by mutableFloatStateOf(1f)
        private set
    private var pan by mutableStateOf(Offset.Zero)

    fun reset() = to(1f, Offset.Zero)

    private fun to(newScale: Float, newPan: Offset) {
        scale = newScale.coerceIn(1f, MAX_ZOOM)
        val room = Offset(size.width * (scale - 1) / 2, size.height * (scale - 1) / 2)
        pan = Offset(newPan.x.coerceIn(-room.x, room.x), newPan.y.coerceIn(-room.y, room.y))
    }

    /** Two fingers or a double tap zoom in. [onChange] follows each of those, [onTap] a single tap. */
    fun gestures(onChange: () -> Unit = {}, onTap: (() -> Unit)? = null): Modifier = Modifier
        .pointerInput(this) {
            detectTapGestures(
                onDoubleTap = { to(if (scale > 1f) 1f else 2.5f, Offset.Zero); onChange() },
                onTap = onTap?.let { tap -> { tap() } },
            )
        }
        .pointerInput(this) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val event = awaitPointerEvent()
                    // One finger on an unzoomed photo is left to the swipes.
                    if (event.changes.count { it.pressed } > 1 || scale > 1f) {
                        to(scale * event.calculateZoom(), pan + event.calculatePan())
                        onChange()
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        }

    val shown: Modifier = Modifier.graphicsLayer {
        scaleX = scale
        scaleY = scale
        translationX = pan.x
        translationY = pan.y
    }
}

/** Over the preview of a photo that is zoomed in: the original, with the details. */
@Composable
fun ZoomedIn(model: MainViewModel, entry: MediaEntry, zoom: Zoom) {
    if (zoom.scale > 1.2f && !entry.isVideo) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current).data(model.original(entry)).size(ZOOM_PX).build(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
