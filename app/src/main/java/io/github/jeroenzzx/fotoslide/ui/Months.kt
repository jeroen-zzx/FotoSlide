package io.github.jeroenzzx.fotoslide.ui

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.jeroenzzx.fotoslide.R
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.Month
import io.github.jeroenzzx.fotoslide.data.months
import java.text.DateFormat
import java.time.format.TextStyle
import java.util.Date

/** The photo's date; tapping it jumps to another month. */
@Composable
fun DateButton(entry: MediaEntry, onClick: () -> Unit) = Text(
    DateFormat.getDateInstance(DateFormat.LONG).format(Date(entry.dateMillis)) + " ▾",
    Modifier.clip(Fold.Corner).focusLine(INSIDE).clickable(onClickLabel = stringResource(R.string.jump_title), onClick = onClick).padding(8.dp),
    style = MaterialTheme.typography.bodyMedium, color = Fold.Sand,
)

/** Stands in for the date where the order is by size, so there are no months to go to. */
@Composable
fun SizeAndDate(entry: MediaEntry) = Row(Modifier.padding(8.dp), Arrangement.spacedBy(8.dp)) {
    val style = MaterialTheme.typography.bodyMedium
    Text(Formatter.formatShortFileSize(LocalContext.current, entry.sizeBytes), style = style, color = Fold.Sand, maxLines = 1)
    Text(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(entry.dateMillis)), style = style, color = Fold.Quiet, maxLines = 1)
}

/** Picks a year and then a month, and gives the place of its first photo. */
@Composable
fun MonthDialog(entries: List<MediaEntry>, loading: Boolean, onDismiss: () -> Unit, onJump: (Int) -> Unit) {
    val years = remember(entries) { entries.months().groupBy { it.month.year }.toList() }
    val locale = LocalConfiguration.current.locales[0]
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { QuietButton(stringResource(R.string.cancel), onDismiss) },
        title = { Text(stringResource(R.string.jump_title)) },
        text = {
            Column {
                if (loading) Text(stringResource(R.string.jump_loading), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall)
                LazyColumn {
                    years.forEach { (year, months) ->
                        item(year) { JumpRow("$year", months.sumOf(Month::count), 0) { open = year.takeIf { it != open } } }
                        if (open == year) items(months, key = { it.month.toString() }) {
                            val name = it.month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
                            JumpRow(name, it.count, 24) { onJump(it.first) }
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun JumpRow(name: String, count: Int, indent: Int, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().focusLine(INSIDE).clickable(onClick = onClick).padding(start = indent.dp).padding(vertical = 12.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
) {
    Text(name)
    Text(pluralStringResource(R.plurals.count_photos, count, count), color = MaterialTheme.colorScheme.onSurfaceVariant)
}
