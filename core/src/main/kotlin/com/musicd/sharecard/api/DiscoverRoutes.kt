package com.musicd.sharecard.api

import com.musicd.sharecard.Log
import com.musicd.sharecard.api.Json.putOrNull
import com.musicd.sharecard.discover.NewMusic
import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.genre.Genres
import com.musicd.sharecard.genre.Years
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** The focus a question carries, for Discover and for the library alike. */
internal fun focusIn(request: Request): Focus =
    Focus.parse(request.param("with"), request.param("without"), request.param("from"), request.param("to"))

/** The Discover screen. */
internal class DiscoverRoutes(private val newMusic: NewMusic?) {

    /**
     * Records, and why each one is on the screen. `with` and `without` name the genres and
     * styles it is narrowed to, and `from` and `to` the decades.
     *
     * Facts and links only. Nothing anybody wrote about a record comes back
     * through here, just the address of where they published it.
     */
    fun newMusicRoute(request: Request): Response {
        val engine = newMusic ?: return Json.obj(JSONObject().put("picks", JSONArray()))
        if (request.param("refresh") == "1") engine.forget()
        val focus = focusIn(request)
        // How many records the page has already: it is answered when there are more, or no more to come.
        val have = request.param("have")?.toIntOrNull() ?: NewMusic.ALL
        val screen = runCatching { engine.screen(focus, have = have) }
            .onFailure { Log.w(API_TAG, "could not find new music: ${it.message}") }
            .getOrDefault(NewMusic.Screen(emptyList(), whole = false))
        return Json.obj(
            JSONObject().put(
                "picks",
                JSONArray(
                    screen.picks.map {
                        JSONObject()
                            .put("artist", it.artist)
                            .put("album", it.album)
                            .put("released", it.released)
                            .put("why", it.why)
                            .put("heard", it.heard)
                            .putOrNull("art", it.art?.let(::artLink))
                            .putOrNull("readAt", it.readAt)
                            .putOrNull("readAtName", it.readAtName)
                    }
                )
            ).put("more", screen.more).putOrNull("notice", if (screen.whole) null else NOT_WHOLE)
        )
    }

    /** The genres there are to choose from, each with its styles, and the decades. */
    fun genresRoute(): Response = Json.obj(
        JSONObject().put(
            "genres",
            JSONArray(
                Genres.ALL.map {
                    JSONObject().put("key", it.key).put("title", it.title).put("styles", JSONArray(it.styles))
                }
            )
        ).put("decades", JSONArray(Years.upTo(LocalDate.now().year)))
    )

    private companion object {
        const val NOT_WHOLE = "Some of this could not be looked up. Press refresh to try again."
    }
}
