package io.github.jeroenzzx.fotoslide.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import java.io.File

/** The originals another app gets to read, kept for a day so it has the time to. */
class ShareFiles(private val context: Context) {
    private val root = File(context.cacheDir, "shared")

    val freeBytes: Long get() = context.cacheDir.usableSpace

    /** Where the original goes. A changed file has a new etag, so it is fetched again. */
    fun target(entry: MediaEntry): File = File(File(root, safe("${entry.id}-${entry.etag}")), safe(entry.name))

    fun tidy(now: Long = System.currentTimeMillis()) {
        root.listFiles()?.filter { now - it.lastModified() > KEEP_MILLIS }?.forEach(File::deleteRecursively)
    }

    fun clear() {
        root.deleteRecursively()
    }

    /** Android's share sheet for [entries]; those from the server must have been fetched. */
    fun intent(entries: List<MediaEntry>): Intent {
        val uris: List<Uri> = entries.map {
            if (it.source == Source.PHONE) it.location.toUri() else FileProvider.getUriForFile(context, "${context.packageName}.files", target(it))
        }
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        // The share sheet itself may read what is in the clip, and so show a thumbnail.
        send.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        send.setType(commonType(entries.map(MediaEntry::mimeType))).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, null)
    }

    companion object {
        private const val KEEP_MILLIS = 24 * 60 * 60_000L

        /** A server's file name as one plain path segment that fits on the phone, extension kept. */
        fun safe(name: String): String {
            val clean = name.replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"), "_").trimStart('.').ifBlank { "file" }
            if (clean.length <= 80) return clean
            val extension = clean.substringAfterLast('.', "").take(10)
            return clean.take(69) + if (extension.isEmpty()) "" else ".$extension"
        }

        fun commonType(types: List<String>): String {
            types.distinct().singleOrNull()?.let { return it }
            return types.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
        }
    }
}
