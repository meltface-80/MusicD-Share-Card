package com.musicd.sharecard.meta

import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.meta.Similar.Act
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONArray
import org.json.JSONObject

/** Reads what ListenBrainz, MusicBrainz and Deezer answer for [Similar]. */
internal object SimilarAnswers {

    /**
     * The acts in a ListenBrainz answer, at most [Similar.WANTED].
     *
     * The rows may be wrapped in further arrays, and anything without both an id and a
     * name is passed over. The shape is documented and not seen on the wire.
     */
    fun listenBrainzActs(body: String): List<Act> {
        val root = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        val out = LinkedHashMap<String, Act>()
        walk(root) { row ->
            val id = row.strOrNull("artist_mbid") ?: return@walk
            val name = row.strOrNull("name") ?: row.strOrNull("artist_name") ?: return@walk
            if (name.isBlank()) return@walk
            if (out.size < Similar.WANTED) out.putIfAbsent(id, Act(name, id, null, null))
        }
        return out.values.toList()
    }

    private fun walk(array: JSONArray, each: (JSONObject) -> Unit) {
        for (i in 0 until array.length()) {
            when (val item = array.opt(i)) {
                is JSONObject -> each(item)
                is JSONArray -> walk(item, each)
                else -> {}
            }
        }
    }

    /**
     * The earliest studio album in a MusicBrainz browse of release groups.
     *
     * The type is checked although the request asked for albums only: that the server
     * was asked to filter does not show that it did. A live record or a compilation is
     * an album with a secondary type, and is not the one to start somebody on.
     */
    fun musicBrainzAlbum(json: JSONObject): Pair<String?, Int?> =
        earliest(json.optJSONArray("release-groups"), "first-release-date") { group ->
            group.str("primary-type").equals("Album", ignoreCase = true) &&
                (group.optJSONArray("secondary-types")?.length() ?: 0) == 0
        }

    /**
     * The earliest album in Deezer's list for an artist. The list holds every release,
     * so a row must say it is an album; an act with none keeps only its name. Its dates
     * are the edition's, good enough to choose by and not to show.
     */
    fun deezerAlbum(json: JSONObject?): String? =
        earliest(json?.optJSONArray("data"), "release_date") { row ->
            row.str("record_type").equals("album", ignoreCase = true)
        }.first

    private fun earliest(
        rows: JSONArray?,
        dateKey: String,
        isAlbum: (JSONObject) -> Boolean
    ): Pair<String?, Int?> {
        val albums = (0 until (rows?.length() ?: 0)).mapNotNull { i ->
            val row = rows?.optJSONObject(i)?.takeIf(isAlbum)
            val title = row?.strOrNull("title")?.takeIf { it.isNotBlank() }
            val year = row?.let { yearOf(it.str(dateKey)) }
            if (title == null || year == null) null else title to year
        }
        val first = albums.minByOrNull { it.second } ?: return null to null
        return Normalize.albumName(first.first) to first.second
    }

    private fun yearOf(date: String): Int? = date.take(4).toIntOrNull()?.takeIf { it in 1880..2100 }

    /** One Deezer artist worth trying. */
    data class Candidate(val id: String, val name: String, val fans: Int)

    /**
     * The artists in a Deezer search that carry [artist]'s name, most followed first.
     *
     * Several acts can share a name, and the followers tell the famous one from the
     * rest. They only decide the order: a small act must still be found.
     */
    fun deezerCandidates(json: JSONObject?, artist: String): List<Candidate> =
        deezerArtists(json)
            .filter { Normalize.namesOverlap(it.name, artist) }
            .sortedByDescending { it.fans }

    /** Related acts as (Deezer id, name), in Deezer's own order, at most [Similar.WANTED]. */
    fun deezerRelated(json: JSONObject?): List<Pair<String, String>> =
        deezerArtists(json).take(Similar.WANTED).map { it.id to it.name }

    private fun deezerArtists(json: JSONObject?): List<Candidate> {
        val data = json?.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Candidate>()
        for (i in 0 until data.length()) {
            val row = data.optJSONObject(i) ?: continue
            val id = idOf(row) ?: continue
            val name = row.strOrNull("name")?.takeIf { it.isNotBlank() } ?: continue
            out += Candidate(id, name, row.optInt("nb_fan", 0))
        }
        return out
    }

    /** Deezer writes an id as a number, which the string readers do not hand back. */
    private fun idOf(row: JSONObject): String? =
        row.strOrNull("id")
            ?: row.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" }
}
