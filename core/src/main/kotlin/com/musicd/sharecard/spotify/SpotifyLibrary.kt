package com.musicd.sharecard.spotify

import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.meta.urlEncode
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONObject

/** An album or a playlist in somebody's library. */
internal data class Kept(
    val uri: String,
    val name: String,
    /** The act, or whose playlist it is. */
    val by: String,
    val released: String,
    val songs: Int,
    val artUrl: String
)

/** The person's own library at Spotify: what is saved in it, and saving an album to it. */
internal class SpotifyLibrary(
    private val api: SpotifyApi,
    /** For the heart under the card, which does not wait long for anybody. */
    private val quick: SpotifyApi,
    private val signIn: SpotifySignIn,
    private val clock: () -> Long = System::currentTimeMillis
) {

    /** What there is to choose from. The page names it by [wire], and Spotify asks the person about [scope]. */
    enum class Shelf(val wire: String, val path: String, val scope: String) {
        ALBUMS("albums", "/me/albums", "user-library-read"),
        PLAYLISTS("playlists", "/me/playlists", "playlist-read-private");

        companion object {
            fun of(wire: String): Shelf? = entries.firstOrNull { it.wire == wire }
        }
    }

    /** As many as Spotify gives at a time, out of [total]. [next] is where to go on, or null at the end. */
    class Page(val items: List<Kept>, val total: Int, val next: Int?)

    private class Read(val at: Long, val pages: MutableMap<Int, Page> = HashMap())

    /** Read once and kept while the app runs, for an hour or until somebody presses Refresh. */
    private val shelves = HashMap<Shelf, Read>()

    private val notes = AttemptLog(MAX_NOTES, "Spotify")

    fun attempts(): List<String> = notes.all()

    /** Whether the person has allowed all of it. Nobody has who signed in before there was a library here. */
    val isAllowed: Boolean get() = NEEDED.all(signIn::allows)

    /** The part of a [shelf] that starts at [from]. [again] forgets what was read before. */
    @Synchronized
    fun page(shelf: Shelf, from: Int, again: Boolean = false): Page {
        val read = shelves[shelf]?.takeUnless { again || from == 0 && clock() - it.at > KEPT_MS }
            ?: Read(clock()).also { shelves[shelf] = it }
        return read.pages.getOrPut(from) { ask(shelf, from) }
    }

    private fun ask(shelf: Shelf, from: Int): Page {
        val answer = api.get("${shelf.path}?limit=$PAGE&offset=$from")
        val total = answer?.optInt("total") ?: 0
        val items = objects(answer?.optJSONArray("items"))
            .mapNotNull { if (shelf == Shelf.ALBUMS) album(it.optJSONObject("album")) else playlist(it) }
        notes.note("${shelf.wire}: ${items.size} from $from, of $total")
        return Page(items, total, (from + PAGE).takeIf { it < total })
    }

    /** One that was taken down keeps its place in a library, without a name. */
    private fun album(json: JSONObject?): Kept? {
        val name = json?.strOrNull("name") ?: return null
        return Kept(
            json.str("uri"), name, actsOf(json), json.str("release_date"), json.optInt("total_tracks"), sleeve(json)
        )
    }

    private fun playlist(json: JSONObject): Kept? {
        val name = json.strOrNull("name") ?: return null
        val songs = (json.optJSONObject("items") ?: json.optJSONObject("tracks"))?.optInt("total") ?: 0
        return Kept(
            json.str("uri"), name, json.optJSONObject("owner")?.str("display_name").orEmpty(), "", songs, sleeve(json)
        )
    }

    /** The smallest that is still sharp on a tile. They come widest first, and a playlist's have no width. */
    private fun sleeve(json: JSONObject): String {
        val images = objects(json.optJSONArray("images"))
        val sharp = images.lastOrNull { it.optInt("width") >= SHARP } ?: images.firstOrNull()
        return sharp?.str("url").orEmpty()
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
        synchronized(this) { shelves.remove(Shelf.ALBUMS) }
    }

    companion object {
        private const val LIBRARY = "/me/library"
        private const val SAVING = "user-library-modify"

        private val NEEDED = Shelf.entries.map { it.scope } + SAVING

        /**
         * What the person is asked to allow for all of this. The last one is needed by nothing, but
         * Spotify leaves the playlists that others may change out of the list without it.
         */
        val SCOPES: List<String> = NEEDED + "playlist-read-collaborative"

        const val ASK = "Spotify has to ask you once more before Share Card may use your library. " +
            "Settings → Spotify → Sign in again."

        private const val PAGE = 50
        private const val SHARP = 250
        private const val KEPT_MS = 60 * 60 * 1000L
        private const val MAX_NOTES = 6
    }
}
