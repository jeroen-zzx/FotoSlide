package io.github.jeroenzzx.fotoslide.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Remembers which files are in each album. Listing an album costs the server a lookup per photo, so
 * an album is only listed again when its size or its last photo changed.
 */
class AlbumCache(private val file: File) {
    data class Contents(val count: Int, val last: String?, val ids: Set<String>)

    fun load(): Map<String, Contents> = try {
        val json = JSONObject(file.readText())
        json.keys().asSequence().associateWith { album ->
            val saved = json.getJSONObject(album)
            val ids = saved.getJSONArray("ids")
            Contents(saved.getInt("count"), saved.optString("last").ifEmpty { null }, (0 until ids.length()).mapTo(HashSet(), ids::getString))
        }
    } catch (_: Exception) {
        emptyMap() // Missing or damaged: the albums are just listed again.
    }

    fun save(albums: Map<String, Contents>) {
        val json = JSONObject()
        albums.forEach { (album, contents) ->
            json.put(album, JSONObject().put("count", contents.count).put("last", contents.last.orEmpty()).put("ids", JSONArray(contents.ids)))
        }
        try {
            file.writeText(json.toString())
        } catch (_: IOException) {
            // Only a shortcut for next time.
        }
    }

    fun clear() {
        file.delete()
    }
}
