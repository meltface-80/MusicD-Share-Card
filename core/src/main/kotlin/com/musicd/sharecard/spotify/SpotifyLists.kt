package com.musicd.sharecard.spotify

import org.json.JSONObject

/** The songs of whatever play was pressed on, in its own order. */
internal class SpotifyLists(
    private val api: SpotifyApi,
    private val albums: SpotifyAlbums,
    private val clock: () -> Long = System::currentTimeMillis
) {

    private class Read(val from: String, val songs: List<Song>, val at: Long)

    /** The last playlist, which somebody may add a song to. */
    @Volatile private var last: Read? = null

    /**
     * All of them, or null where Spotify does not tell: it keeps the playlists it makes itself to
     * itself, and a very long one would take too long to read. One that cannot be played is there as
     * [NOTHING], because a place in the list counts it.
     */
    fun songs(from: String): List<Song>? = when {
        from.startsWith(SpotifyAlbums.ALBUM) -> albums.songs(from)
        from.startsWith(PLAYLIST) -> kept(from, "/playlists/${from.removePrefix(PLAYLIST)}/items?$FIELDS&limit=100")
        from.endsWith(LIKED) -> kept(from, "/me/tracks?limit=50")
        else -> null
    }

    private fun kept(from: String, path: String): List<Song>? {
        last?.takeIf { it.from == from && clock() - it.at < KEPT_MS }?.let { return it.songs }
        val songs = try {
            read(path)
        } catch (e: SpotifyRefused) {
            if (e.isPassing) throw e
            null
        }
        if (songs != null) last = Read(from, songs, clock())
        return songs
    }

    private fun read(path: String): List<Song>? {
        val all = ArrayList<Song>()
        do {
            val page = api.get("$path&offset=${all.size}")
            val more = objects(page?.optJSONArray("items"))
            all += more.map { of(it.optJSONObject("item") ?: it.optJSONObject("track")) }
            val total = page?.optInt("total") ?: 0
            if (total > MOST) return null
        } while (more.isNotEmpty() && all.size < total)
        return all
    }

    private fun of(song: JSONObject?) = song?.let(Song::of) ?: NOTHING

    companion object {
        const val PLAYLIST = "spotify:playlist:"

        /** The songs with a heart, which are a list like any other. */
        const val LIKED = ":collection"

        val NOTHING = Song(emptySet(), 0, 0)
        private const val MOST = 1000
        private const val KEPT_MS = 10 * 60 * 1000L
        private const val PART =
            "uri,linked_from(uri),disc_number,track_number,name,artists(name),duration_ms,is_playable"
        private const val FIELDS = "fields=total,items(item($PART),track($PART))"
    }
}
