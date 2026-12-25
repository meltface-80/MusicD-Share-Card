package com.musicd.sharecard.spotify

import com.musicd.sharecard.bool
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.meta.urlEncode
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONObject

/** One song, by every address Spotify may give it, by its place on its record, and as it is read out. */
internal data class Song(
    val uris: Set<String>,
    val disc: Int,
    val number: Int,
    val title: String = "",
    val artist: String = "",
    val lengthMs: Long = 0,
    /** Spotify lists some that it does not play in this country. */
    val canPlay: Boolean = true
) {

    val uri: String get() = uris.first()

    companion object {
        /** A record not sold in this country has its songs swapped for others, and both addresses are given. */
        fun of(json: JSONObject): Song? {
            val uri = json.strOrNull("uri") ?: return null
            val swappedFor = json.optJSONObject("linked_from")?.strOrNull("uri")
            return Song(
                setOfNotNull(uri, swappedFor), json.optInt("disc_number"), json.optInt("track_number"),
                json.str("name"), actsOf(json), json.optLong("duration_ms"), json.bool("is_playable", true)
            )
        }
    }
}

/** Finding a record on Spotify, and the songs of one. */
internal class SpotifyAlbums(private val api: SpotifyApi) {

    /** The records asked about last. Their songs do not change while they play. */
    private val known = object : LinkedHashMap<String, List<Song>>() {
        override fun removeEldestEntry(eldest: Map.Entry<String, List<Song>>) = size > KEPT
    }

    /** Whether [songs] would answer without asking Spotify. */
    fun isKnown(uri: String): Boolean = !uri.startsWith(ALBUM) || synchronized(known) { uri in known }

    /** The songs of an album in order, or none when [uri] is not an album's. */
    fun songs(uri: String): List<Song> {
        if (!uri.startsWith(ALBUM)) return emptyList()
        synchronized(known) { known[uri] }?.let { return it }
        val all = ArrayList<Song>()
        do {
            val page = api.get("/albums/${uri.removePrefix(ALBUM)}/tracks?limit=$PAGE&offset=${all.size}")
            val more = objects(page?.optJSONArray("items")).mapNotNull(Song::of)
            all += more
        } while (more.isNotEmpty() && all.size < (page?.optInt("total") ?: 0))
        synchronized(known) { known[uri] = all }
        return all
    }

    /** The record of this name by this act with its songs, or null when there is no such album. */
    fun find(album: String, artist: String): Record? = addressOf(album, artist)?.let { record(album, artist, it) }

    /** The record at [uri], or null where that has no songs. */
    fun record(album: String, artist: String, uri: String): Record? =
        Record(album, artist, songs(uri).map { it.uri }).takeIf { it.songs.isNotEmpty() }

    /** Where Spotify keeps the album of this name by this act, or null: another one is worse than none. */
    fun addressOf(album: String, artist: String): String? {
        val title = Normalize.stripEdition(album)
        val act = Normalize.primaryArtist(artist)
        return listOf("album:$title artist:$act", "$act $title").firstNotNullOfOrNull { words ->
            val found = api.get("/search?type=album&limit=$FOUND&q=${urlEncode(words)}")
            pick(objects(found?.optJSONObject("albums")?.optJSONArray("items")), title, act)
        }
    }

    internal companion object {
        const val ALBUM = "spotify:album:"
        private const val KEPT = 30
        private const val PAGE = 50

        /** As many as Spotify gives an app of one's own at a time. */
        private const val FOUND = 10

        /**
         * The row that is this record. Both names have to match, and of those that do the one
         * called exactly this comes first: "Goo" before "Goo (Deluxe Edition)", an album before a single.
         */
        fun pick(rows: List<JSONObject>, title: String, act: String): String? = rows
            .filter { row ->
                Normalize.namesOverlap(Normalize.stripEdition(row.str("name")), title) &&
                    objects(row.optJSONArray("artists")).any { Normalize.namesOverlap(it.str("name"), act) }
            }
            .minByOrNull { row ->
                val exact = Normalize.text(row.str("name")) == Normalize.text(title)
                (if (exact) 0 else 2) + (if (row.str("album_type") == "album") 0 else 1)
            }
            ?.strOrNull("uri")
    }
}
