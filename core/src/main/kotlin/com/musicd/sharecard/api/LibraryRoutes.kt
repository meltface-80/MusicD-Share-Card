package com.musicd.sharecard.api

import com.musicd.sharecard.api.Json.putOrNull
import com.musicd.sharecard.bool
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.spotify.Kept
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
     * One part of a shelf, and with `next` where the rest starts. `refresh=1` reads it again.
     * It is somebody's own collection, so it is not for the whole house.
     */
    fun read(request: Request): Response = access.guard(request) {
        connected(spotify) { spotify ->
            val shelf = Shelf.of(request.param("shelf").orEmpty())
                ?: return@connected Json.error(400, "There is no such shelf.")
            if (!spotify.library.isAllowed) return@connected Json.obj(JSONObject().put("signIn", true))
            val from = request.param("from")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val page = spotify.library.page(shelf, from, again = request.param("refresh") == "1")
            Json.obj(
                JSONObject().put("items", Json.array(page.items.map { item(shelf, it) }))
                    .put("total", page.total).put("next", page.next ?: JSONObject.NULL)
            )
        }
    }

    /** Named as Discover's records are, so that one of these opens on the same screen. */
    private fun item(shelf: Shelf, kept: Kept) = JSONObject()
        .put("uri", kept.uri)
        .put("album", kept.name)
        .put("artist", kept.by)
        .put("released", if (shelf == Shelf.PLAYLISTS) songs(kept.songs) else kept.released)
        .put("isPlaylist", shelf == Shelf.PLAYLISTS)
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
