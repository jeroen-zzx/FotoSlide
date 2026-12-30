package io.github.jeroenzzx.fotoslide.data

import io.github.jeroenzzx.fotoslide.net.percentDecode
import org.json.JSONArray
import org.json.JSONObject

enum class Source { CLOUD, PHONE }

/** One photo or video, on the server or on the phone. */
data class MediaEntry(
    val source: Source,
    /** The Nextcloud file ID or the MediaStore ID. */
    val id: String,
    /** The WebDAV path or the content URI. */
    val location: String,
    val name: String,
    val mimeType: String,
    val dateMillis: Long,
    val sizeBytes: Long,
    /** The server's version of the file; empty on the phone. */
    val etag: String = "",
    /** On the phone: the folder it is in, such as `DCIM/Camera/`. */
    val folder: String = "",
    /** In pixels, as shown; 0 when nobody measured it. */
    val width: Int = 0,
    val height: Int = 0,
    /** Whether it was a favourite when it was listed; [SortSession.isFavorite] knows about changes since. */
    val isFavorite: Boolean = false,
) {
    val isVideo: Boolean get() = mimeType.startsWith("video/")

    /** The folder it is in, to show: on the server without the part every path starts with. */
    val shownFolder: String
        get() = if (source == Source.PHONE) folder.trimEnd('/')
        else percentDecode(location).substringAfter("/dav/files/").substringAfter('/').substringBeforeLast('/', "").ifEmpty { "/" }

    fun toJson(): JSONObject = JSONObject()
        .put("source", source.name).put("id", id).put("location", location).put("name", name)
        .put("mime", mimeType).put("date", dateMillis).put("size", sizeBytes).put("etag", etag).put("folder", folder)
        .put("width", width).put("height", height).put("favorite", isFavorite)

    companion object {
        fun fromJson(json: JSONObject) = MediaEntry(
            source = Source.valueOf(json.getString("source")),
            id = json.getString("id"),
            location = json.getString("location"),
            name = json.getString("name"),
            mimeType = json.getString("mime"),
            dateMillis = json.getLong("date"),
            sizeBytes = json.getLong("size"),
            etag = json.optString("etag"),
            folder = json.optString("folder"),
            width = json.optInt("width"),
            height = json.optInt("height"),
            isFavorite = json.optBoolean("favorite"),
        )
    }
}

/** Which photos are up for sorting. */
sealed interface Show {
    data object Unsorted : Show
    data object All : Show
    data object Favorites : Show
    data class InAlbum(val albumId: String) : Show

    fun save(): String = when (this) {
        Unsorted -> "unsorted"
        All -> "all"
        Favorites -> "favorites"
        is InAlbum -> "album:$albumId"
    }

    companion object {
        fun from(saved: String?): Show = when {
            saved == "all" -> All
            saved == "favorites" -> Favorites
            saved != null && saved.startsWith("album:") -> InAlbum(saved.removePrefix("album:"))
            else -> Unsorted
        }
    }
}

/** Leaves only one kind of photos of those that are up for sorting. */
enum class Kind {
    ALL, VIDEOS, SCREENSHOTS,
    /** These have to be looked for first. */
    BLURRY,
}

/** What to go through of the photos in a [Show], and in which order. */
data class Filter(val kind: Kind = Kind.ALL, val largestFirst: Boolean = false) {
    /** Whether it makes sense to go on where the user was. With the largest first, the work is always at the start. */
    val keepsPlace: Boolean get() = !largestFirst && kind != Kind.BLURRY

    /** [blurry] holds the IDs of the photos that were found to be blurred. */
    fun of(entries: List<MediaEntry>, blurry: Set<String>, keep: Set<String> = emptySet()): List<MediaEntry> {
        val kept = when (kind) {
            Kind.ALL -> entries
            Kind.VIDEOS -> entries.filter { it.isVideo || it.id in keep }
            Kind.SCREENSHOTS -> entries.filter { isScreenshot(it) || it.id in keep }
            Kind.BLURRY -> entries.filter { it.id in blurry || it.id in keep }
        }
        return if (largestFirst) kept.sortedWith(compareByDescending(MediaEntry::sizeBytes).then(NEWEST_FIRST)) else kept
    }

    fun save(): String = "${kind.name},$largestFirst"

    companion object {
        private val SCREEN = Regex("screen[ _-]?(shot|recording)|scherm(afbeelding|afdruk|opname)|bildschirmfoto", RegexOption.IGNORE_CASE)
        /** An iPhone gives its photos the same kind of name, but takes them in another format. */
        private val IPHONE = Regex("""IMG_\d+( ?\(\d+\))?\.PNG""", RegexOption.IGNORE_CASE)

        fun isScreenshot(entry: MediaEntry): Boolean =
            SCREEN.containsMatchIn(entry.name) || IPHONE.matches(entry.name) || SCREEN.containsMatchIn(if (entry.source == Source.PHONE) entry.folder else entry.location)

        fun from(saved: String?): Filter {
            val parts = saved?.split(',') ?: return Filter()
            return Filter(Kind.entries.firstOrNull { it.name == parts[0] } ?: Kind.ALL, parts.getOrNull(1) == "true")
        }
    }
}

/** An album to sort into: a Nextcloud Photos album, or a folder on the phone. */
data class Album(
    /** The album's WebDAV path, or the phone folder such as `Pictures/Holiday/`. */
    val id: String,
    val name: String,
    val count: Int,
    /** File ID on the server, or content URI on the phone. */
    val cover: String?,
    val isShared: Boolean = false,
)

/** What waits for the user's final word: files to delete and, on the phone, files to move. */
data class Staged(
    val trash: List<MediaEntry> = emptyList(),
    /** Phone files and the folder each goes to. */
    val moves: Map<MediaEntry, String> = emptyMap(),
) {
    fun toJson(): String = JSONObject()
        .put("trash", JSONArray(trash.map(MediaEntry::toJson)))
        .put("moves", JSONArray(moves.map { (entry, folder) -> entry.toJson().put("target", folder) }))
        .toString()

    companion object {
        fun fromJson(text: String): Staged {
            val json = JSONObject(text)
            fun objects(name: String) = json.getJSONArray(name).let { array -> List(array.length(), array::getJSONObject) }
            return Staged(
                trash = objects("trash").map(MediaEntry::fromJson),
                moves = objects("moves").associate { MediaEntry.fromJson(it) to it.getString("target") },
            )
        }
    }
}
