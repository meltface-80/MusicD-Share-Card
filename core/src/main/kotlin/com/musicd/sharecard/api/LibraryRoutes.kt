package com.musicd.sharecard.api

import com.musicd.sharecard.api.Json.putOrNull
import com.musicd.sharecard.bool
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.spotify.Filed
import com.musicd.sharecard.spotify.Kept
import com.musicd.sharecard.spotify.Library
import com.musicd.sharecard.spotify.LibraryView
import com.musicd.sharecard.spotify.LibraryView.Sort
import com.musicd.sharecard.spotify.Spotify
import com.musicd.sharecard.spotify.SpotifyAlbums
import com.musicd.sharecard.spotify.SpotifyLibrary.Shelf
import com.musicd.sharecard.spotify.SpotifyRefused
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONObject

/** The person's own Spotify library: choosing from it, and saving an album to it. */
internal class LibraryRoutes(private val spotify: Spotify?, private val access: Access) {

    /**
     * `many` of a shelf from place `at` on, in the order and with the focus asked for, of what is
     * known of it now. While there is `more` to come, a question that says `have` back is answered
     * when that has changed. `refresh=1` has Spotify asked what is new.
     */
    fun read(request: Request): Response = ownLibrary(request) { library ->
        val shelf = Shelf.of(request.param("shelf").orEmpty())
            ?: return@ownLibrary Json.error(400, "There is no such shelf.")
        val look = library.look(
            shelf, viewOf(request, shelf), number(request, "have"), request.param("refresh") == "1", PATIENCE_MS
        )
        val some = look.items.drop(number(request, "at") ?: 0).take(number(request, "many") ?: MANY)
        val items = some.map { if (shelf == Shelf.ALBUMS) album(it) else playlist(it.kept) }
        Json.obj(told(look).put("items", Json.array(items)).put("matches", look.items.size))
    }

    /** How many of the saved albums are of each genre, style and decade, by the names a focus has for them. */
    fun genres(request: Request): Response = ownLibrary(request) { library ->
        val (look, counts) = library.genres(number(request, "have"), PATIENCE_MS)
        Json.obj(told(look).put("counts", JSONObject(counts)))
    }

    private fun told(look: Library.Look) = JSONObject()
        .put("total", look.total).put("note", look.note).put("more", look.isMore).put("have", look.have)

    /** It is somebody's own collection, so it is not for the whole house. */
    private fun ownLibrary(request: Request, act: (Library) -> Response): Response = access.guard(request) {
        connected(spotify) {
            if (it.library.isAllowed) act(it.library) else Json.obj(JSONObject().put("signIn", true))
        }
    }

    /** A playlist is no record, so it has no genre, and nobody says when it was saved. */
    private fun viewOf(request: Request, shelf: Shelf): LibraryView {
        val order = LibraryView(
            sort = Sort.of(request.param("sort")), isDown = request.param("way") != "up",
            seed = number(request, "seed") ?: 0, find = request.param("find").orEmpty()
        )
        if (shelf == Shelf.PLAYLISTS) return if (order.sort == Sort.RELEASED) order.copy(sort = Sort.ADDED) else order
        return order.copy(focus = focusIn(request), savedWithin = number(request, "saved") ?: 0)
    }

    private fun number(request: Request, name: String) = request.param(name)?.toIntOrNull()?.coerceAtLeast(0)

    private fun album(it: Filed) = item(it.kept).put("album", it.name).put("released", it.released)

    private fun playlist(kept: Kept) =
        item(kept).put("album", kept.name).put("released", songs(kept.songs)).put("isPlaylist", true)

    /** Named as Discover's records are, so that one of these opens on the same screen. */
    private fun item(kept: Kept) = JSONObject()
        .put("uri", kept.uri)
        .put("artist", kept.by)
        .put("isPlaylist", false)
        .put("saved", true)
        .putOrNull("art", kept.artUrl.takeIf { it.isNotEmpty() }?.let(::artLink))

    private fun songs(count: Int) = if (count == 1) "1 song" else "$count songs"

    /** Puts an album in the library or takes it out, by its address or by its names. */
    fun save(request: Request): Response = connected(spotify) { spotify ->
        val body = Json.body(request)
        val album = body.str("album")
        val uri = addressIn(body) ?: spotify.addressOf(album, body.str("artist"))
        if (!uri.startsWith(SpotifyAlbums.ALBUM)) throw SpotifyRefused("Only an album can be saved from here.")
        val saved = body.bool("saved")
        spotify.library.save(uri, saved)
        Json.obj(JSONObject().put("saved", saved).put("uri", uri))
    }

    companion object {
        private const val PATIENCE_MS = 20_000L
        private const val MANY = 60

        private val ADDRESS = Regex("spotify:(album|playlist):[0-9A-Za-z]+")

        /** The address of the album or playlist a command names, or null where it only gives names. */
        fun addressIn(body: JSONObject): String? = body.strOrNull("uri")?.takeIf(ADDRESS::matches)

        /** What only somebody's connected Spotify can answer, and its refusals in its own words. */
        fun connected(spotify: Spotify?, act: (Spotify) -> Response): Response {
            val account = spotify?.takeIf { it.connected }
                ?: return Json.error(503, "Connect Spotify first, in Settings.")
            return try {
                act(account)
            } catch (e: SpotifyRefused) {
                Json.error(400, e.why)
            }
        }
    }
}
