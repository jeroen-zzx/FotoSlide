package io.github.jeroenzzx.fotoslide.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import androidx.core.net.toUri

/** Photos and videos on the phone, through MediaStore. Here an album is a folder. */
class PhoneMedia(context: Context) {
    private val resolver: ContentResolver = context.contentResolver
    private val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)

    /** Everything on the phone, newest first. Blocking. */
    fun list(): List<MediaEntry> {
        val columns = arrayOf(
            FileColumns._ID, FileColumns.MEDIA_TYPE, FileColumns.DISPLAY_NAME, FileColumns.MIME_TYPE,
            FileColumns.DATE_MODIFIED, MediaStore.MediaColumns.DATE_TAKEN, FileColumns.SIZE, FileColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT, MediaStore.MediaColumns.IS_FAVORITE,
        )
        val where = "${FileColumns.MEDIA_TYPE} IN (${FileColumns.MEDIA_TYPE_IMAGE}, ${FileColumns.MEDIA_TYPE_VIDEO})"
        val found = ArrayList<MediaEntry>()
        resolver.query(collection, columns, where, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val isVideo = cursor.getInt(1) == FileColumns.MEDIA_TYPE_VIDEO
                val base = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                found += MediaEntry(
                    source = Source.PHONE,
                    id = id.toString(),
                    location = ContentUris.withAppendedId(base, id).toString(),
                    name = cursor.getString(2).orEmpty(),
                    mimeType = cursor.getString(3) ?: if (isVideo) "video/*" else "image/*",
                    dateMillis = cursor.getLong(5).takeIf { it > 0 } ?: (cursor.getLong(4) * 1000),
                    sizeBytes = cursor.getLong(6),
                    folder = cursor.getString(7).orEmpty(),
                    width = cursor.getInt(8),
                    height = cursor.getInt(9),
                    isFavorite = cursor.getInt(10) == 1,
                )
            }
        }
        return found.sortedWith(NEWEST_FIRST)
    }

    /** Moves a file; the user must have allowed changing it (`MediaStore.createWriteRequest`). */
    fun move(entry: MediaEntry, folder: String): Boolean = runCatching {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.RELATIVE_PATH, folder) }
        resolver.update(entry.location.toUri(), values, null, null) > 0
    }.getOrDefault(false)

    companion object {
        /** The folders Android lets an app move photos and videos to. */
        private val TARGET_ROOTS = listOf("DCIM/", "Pictures/")
        const val CAMERA = "DCIM/Camera/"

        /**
         * What to show of [all]. Unsorted leaves out files that are in an album already, unless
         * [folder] itself was chosen to sort.
         */
        fun select(all: List<MediaEntry>, show: Show, folder: String, albums: List<Album>): List<MediaEntry> = when (show) {
            is Show.InAlbum -> all.filter { it.folder == show.albumId }
            Show.Favorites -> all.filter(MediaEntry::isFavorite)
            Show.All -> all.filter { folder == "/" || it.folder == folder }
            Show.Unsorted -> {
                val sorted = albums.mapTo(HashSet(), Album::id)
                all.filter { if (folder == "/") it.folder !in sorted else it.folder == folder }
            }
        }

        fun albums(entries: List<MediaEntry>, created: Collection<String>): List<Album> {
            val byFolder = entries.groupBy(MediaEntry::folder)
            return (byFolder.keys + created)
                .filter { folder -> folder != CAMERA && TARGET_ROOTS.any { folder.startsWith(it) && folder != it } }
                .map { folder -> Album(folder, folderName(folder), byFolder[folder]?.size ?: 0, byFolder[folder]?.first()?.location) }
                .sortedBy { it.name.lowercase() }
        }

        fun folderName(folder: String): String = folder.trimEnd('/').substringAfterLast('/')
    }
}
