package com.musicd.sharecard.api

import com.musicd.sharecard.api.Json.putOrNull
import com.musicd.sharecard.api.LibraryRoutes.Companion.connected
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.spotify.Spotify
import com.musicd.sharecard.spotify.UpNext
import org.json.JSONArray
import org.json.JSONObject

/** The songs that are still to come: what they are, another order for them, and going to one. */
internal class UpNextRoutes(
    private val spotify: Spotify?,
    private val player: PlayerRoutes,
    private val access: Access
) {

    /** With the records that wait behind them. `can` says which of the songs may be moved or taken out. */
    fun read(request: Request): Response = access.guard(request) {
        connected(spotify) { Json.obj(told(it, it.upNext.look())) }
    }

    /** `was` is the songs as the page showed them, and `order` the places in it of those to come, in their order. */
    fun change(request: Request): Response = connected(spotify) {
        val body = Json.body(request)
        val order = body.optJSONArray("order") ?: return@connected Json.error(400, "No order named.")
        val places = List(order.length()) { at -> order.optInt(at, -1) }
        Json.obj(told(it, it.upNext.change(seen(body), places)))
    }

    /** `at` is the place in `was` of the song to go to. */
    fun goTo(request: Request): Response = connected(spotify) {
        val body = Json.body(request)
        player.answer(request, it.upNext.goTo(seen(body), body.optInt("at", -1)), body)
    }

    private fun seen(body: JSONObject): List<String> {
        val was = body.optJSONArray("was") ?: JSONArray()
        return List(was.length()) { was.opt(it)?.toString().orEmpty() }
    }

    private fun told(spotify: Spotify, next: UpNext): JSONObject {
        val songs = next.told.mapIndexed { at, song ->
            JSONObject().put("uri", song.uri).put("title", song.title).put("artist", song.artist)
                .put("album", song.album).put("lengthMs", song.lengthMs).put("can", at in next.open)
                .putOrNull("art", song.artUrl.takeIf { it.isNotEmpty() }?.let(::artLink))
        }
        val waiting = spotify.state.waiting.map { JSONObject().put("album", it.album).put("artist", it.artist) }
        return JSONObject().put("next", Json.array(songs)).put("waiting", Json.array(waiting)).put("note", next.note)
    }
}
