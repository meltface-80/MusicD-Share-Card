package com.musicd.sharecard.meta

import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.meta.Similar.Act
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONArray
import org.json.JSONObject

/** Reads what ListenBrainz and Deezer answer for [Similar]. */
internal object SimilarAnswers {

    /**
     * The acts in a ListenBrainz answer, at most [Similar.MOST].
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
            if (out.size < Similar.MOST) out.putIfAbsent(id, Act(name, mbid = id))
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
     * The album in Deezer's list for an artist that most people keep. The list holds every
     * release, so a row must say it is an album. A concert or a collection says that as well,
     * and only its name gives it away.
     */
    fun bestKnownAlbum(json: JSONObject?): String? {
        val rows = json?.optJSONArray("data") ?: return null
        return (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
            .filter { it.str("record_type").equals("album", ignoreCase = true) && it.str("title").isNotBlank() }
            .filterNot { Normalize.isCollection(it.str("title")) }
            .maxByOrNull { it.optInt("fans", 0) }
            ?.let { Normalize.albumName(it.str("title")) }
    }

    /** One Deezer artist worth trying. */
    data class Candidate(val id: String, val name: String, val fans: Int)

    /**
     * The artists in a Deezer search that carry [artist]'s name: those with exactly that name
     * first, or Air would be taken for Air Supply, and of these the most followed.
     *
     * Several acts can share a name, and the followers tell the famous one from the
     * rest. They only decide the order: a small act must still be found.
     */
    fun deezerCandidates(json: JSONObject?, artist: String): List<Candidate> =
        deezerArtists(json)
            .filter { Normalize.namesOverlap(it.name, artist) }
            .sortedWith(
                compareByDescending<Candidate> { Normalize.act(it.name) == Normalize.act(artist) }
                    .thenByDescending { it.fans }
            )

    /** Related acts in Deezer's own order, at most [Similar.MOST]. */
    fun deezerRelated(json: JSONObject?): List<Act> =
        deezerArtists(json).take(Similar.MOST).map { Act(it.name, deezerId = it.id) }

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
