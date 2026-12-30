package io.github.jeroenzzx.fotoslide.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.Message
import io.github.jeroenzzx.fotoslide.R
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.PhotoInfo
import java.text.DateFormat
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale

/** What there is to know about a photo. What the camera wrote comes in a moment later. */
@Composable
fun InfoDialog(model: MainViewModel, entry: MediaEntry, albums: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val read by produceState<Pair<Boolean, PhotoInfo?>>(false to null, entry.id) { value = true to model.info(entry) }
    val (ready, camera) = read
    val place = camera?.latitude?.let { latitude -> camera.longitude?.let { String.format(Locale.ROOT, "%.5f,%.5f", latitude, it) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { QuietButton(stringResource(R.string.close), onDismiss) },
        // Only when tapped does the place leave the app, for the map the user has.
        dismissButton = if (place == null) null else ({
            QuietButton(stringResource(R.string.info_map), {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, "geo:$place?q=$place".toUri()))
                } catch (_: ActivityNotFoundException) {
                    model.show(Message(R.string.info_no_map))
                }
            })
        }),
        title = { Text(stringResource(R.string.info)) },
        text = {
            SelectionContainer {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                    Fact(R.string.info_name, entry.name)
                    Fact(
                        R.string.info_date,
                        camera?.taken?.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.SHORT).withLocale(locale))
                            ?: DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, locale).format(Date(entry.dateMillis)),
                    )
                    val size = Formatter.formatShortFileSize(context, entry.sizeBytes)
                    Fact(R.string.info_size, if (entry.width > 0 && entry.height > 0) "$size, ${entry.width} × ${entry.height}" else size)
                    Fact(R.string.info_folder, entry.shownFolder)
                    if (albums.isNotEmpty()) Fact(R.string.albums, albums)
                    camera?.camera?.let { Fact(R.string.info_camera, it) }
                    camera?.exposure?.let { Fact(R.string.info_exposure, it) }
                    if (place != null) Fact(R.string.info_place, place.replace(",", ", "))
                    if (!ready) Text(stringResource(R.string.info_reading), style = MaterialTheme.typography.bodySmall, color = Fold.Quiet)
                }
            }
        },
    )
}

@Composable
private fun Fact(name: Int, value: String) = Column {
    Text(stringResource(name), style = MaterialTheme.typography.labelMedium, color = Fold.Quiet)
    Text(value, color = Fold.Sand)
}
