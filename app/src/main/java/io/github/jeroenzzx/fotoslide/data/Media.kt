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
) {
    val isVideo: Boolean get() = mimeType.startsWith("video/")

    /** The folder it is in, to show: on the server without the part every path starts with. */
    val shownFolder: String
        get() = if (source == Source.PHONE) folder.trimEnd('/')
        else percentDecode(location).substringAfter("/dav/files/").substringAfter('/').substringBeforeLast('/', "").ifEmpty { "/" }

    fun toJson(): JSONObject = JSONObject()
        .put("source", source.name).put("id", id).put("location", location).put("name", name)
        .put("mime", mimeType).put("date", dateMillis).put("size", sizeBytes).put("etag", etag).put("folder", folder)
        .put("width", width).put("height", height)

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
        )
    }
}

/** Which photos are up for sorting. */
sealed interface Show {
    data object Unsorted : Show
    data object All : Show
    data class InAlbum(val albumId: String) : Show

    fun save(): String = when (this) {
        Unsorted -> "unsorted"
        All -> "all"
        is InAlbum -> "album:$albumId"
    }

    companion object {
        fun from(saved: String?): Show = when {
            saved == "all" -> All
            saved != null && saved.startsWith("album:") -> InAlbum(saved.removePrefix("album:"))
            else -> Unsorted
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
