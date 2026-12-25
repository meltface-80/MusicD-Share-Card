package com.musicd.sharecard.spotify

import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.meta.urlEncode
import com.musicd.sharecard.str
import org.json.JSONArray
import org.json.JSONObject

/** An album or a playlist in somebody's library. */
internal data class Kept(
    val uri: String,
    val name: String,
    /** The act, or whose playlist it is. */
    val by: String,
    val released: String,
    val songs: Int,
    val artUrl: String,
    /** When it was saved, as "2026-12-24T20:15:00Z". */
    val addedAt: String = ""
) {

    companion object {
        /** An album as Spotify tells of it, in a library or out of it. */
        fun album(json: JSONObject, addedAt: String = "") = Kept(
            json.str("uri"), json.str("name"), actsOf(json), json.str("release_date"), json.optInt("total_tracks"),
            sleeve(json), addedAt
        )

        /** The smallest that is still sharp on a tile. They come widest first, and a playlist's have no width. */
        fun sleeve(json: JSONObject): String {
            val images = objects(json.optJSONArray("images"))
            val sharp = images.lastOrNull { it.optInt("width") >= SHARP } ?: images.firstOrNull()
            return sharp?.str("url").orEmpty()
        }

        private const val SHARP = 250
    }
}

/** The person's own library at Spotify: what is saved in it, and saving an album to it. */
internal class SpotifyLibrary(
    private val api: SpotifyApi,
    /** For the heart under the card, which does not wait long for anybody. */
    private val quick: SpotifyApi,
    private val signIn: SpotifySignIn
) {

    /** What there is to choose from. The page names it by [wire], and Spotify asks the person about [scope]. */
    enum class Shelf(val wire: String, val path: String, val scope: String) {
        ALBUMS("albums", "/me/albums", "user-library-read"),
        PLAYLISTS("playlists", "/me/playlists", "playlist-read-private");

        companion object {
            fun of(wire: String): Shelf? = entries.firstOrNull { it.wire == wire }
        }
    }

    /** As many as were asked for, out of [total]. */
    class Part(val items: List<Kept>, val total: Int)

    private val notes = AttemptLog(MAX_NOTES, "Spotify")

    fun attempts(): List<String> = notes.all()

    /** Whether the person has allowed all of it. Nobody has who signed in before there was a library here. */
    val isAllowed: Boolean get() = NEEDED.all(signIn::allows)

    /** [many] of a [shelf], or as many as there are, from place [from] on. */
    fun part(shelf: Shelf, from: Int, many: Int): Part {
        val answer = api.get("${shelf.path}?limit=$many&offset=$from")
        val items = answer?.optJSONArray("items") ?: JSONArray()
        // One that is not given counts all the same, and those after it are found by their place.
        val rows = List(items.length()) { items.optJSONObject(it) ?: JSONObject() }
        return Part(rows.map(if (shelf == Shelf.ALBUMS) ::album else ::playlist), answer?.optInt("total") ?: 0)
    }

    /** Whether the person has allowed this too. Nobody has who signed in before there was a Home. */
    val tellsPlayed: Boolean get() = signIn.allows(PLAYED)

    /** The albums of the last fifty songs, on whichever player, with the newest first. Spotify tells no more. */
    fun played(): List<Kept> = objects(api.get("/me/player/recently-played?limit=50")?.optJSONArray("items"))
        .map { album(it.optJSONObject("track") ?: JSONObject()) }
        .filter { it.uri.isNotEmpty() && it.name.isNotEmpty() }
        .distinctBy { it.uri }

    /** One that was taken down keeps its place in a library, without a name. */
    private fun album(saved: JSONObject): Kept =
        Kept.album(saved.optJSONObject("album") ?: JSONObject(), saved.str("added_at"))

    private fun playlist(json: JSONObject): Kept {
        val songs = (json.optJSONObject("items") ?: json.optJSONObject("tracks"))?.optInt("total") ?: 0
        return Kept(
            json.str("uri"), json.str("name"), json.optJSONObject("owner")?.str("display_name").orEmpty(), "", songs,
            Kept.sleeve(json)
        )
    }

    /** Whether the album at [uri] is saved, or null when Spotify does not say. Not allowed to look is "no". */
    fun has(uri: String): Boolean? = try {
        signIn.allows(Shelf.ALBUMS.scope) && quick.list("$LIBRARY/contains?uris=${urlEncode(uri)}").optBoolean(0)
    } catch (e: SpotifyRefused) {
        notes.note("whether it is saved is not known: ${e.why}")
        null
    }

    fun save(uri: String, saved: Boolean) {
        if (!signIn.allows(SAVING)) throw SpotifyRefused(ASK)
        val what = "$LIBRARY?uris=${urlEncode(uri)}"
        if (saved) api.put(what) else api.delete(what)
        notes.note("$uri: ${if (saved) "saved" else "taken out"}")
    }

    companion object {
        private const val LIBRARY = "/me/library"
        private const val SAVING = "user-library-modify"
        private const val PLAYED = "user-read-recently-played"

        private val NEEDED = Shelf.entries.map { it.scope } + SAVING

        /**
         * What the person is asked to allow for all of this. The last one is needed by nothing, but
         * Spotify leaves the playlists that others may change out of the list without it.
         */
        val SCOPES: List<String> = NEEDED + PLAYED + "playlist-read-collaborative"

        const val ASK = "Spotify has to ask you once more before Share Card may use your library. " +
            "Settings → Spotify → Sign in again."

        private const val MAX_NOTES = 6
    }
}
