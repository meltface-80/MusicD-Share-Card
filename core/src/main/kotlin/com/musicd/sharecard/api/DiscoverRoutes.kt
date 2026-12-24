package com.musicd.sharecard.api

import com.musicd.sharecard.Log
import com.musicd.sharecard.api.Json.putOrNull
import com.musicd.sharecard.discover.NewMusic
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import org.json.JSONArray
import org.json.JSONObject

/** The Discover screen. */
internal class DiscoverRoutes(private val newMusic: NewMusic?) {

    /**
     * New records, and why each one is on the screen.
     *
     * Facts and links only. Nothing anybody wrote about a record comes back
     * through here, just the address of where they published it.
     */
    fun newMusicRoute(request: Request): Response {
        val engine = newMusic ?: return Json.obj(JSONObject().put("picks", JSONArray()))
        if (request.param("refresh") == "1") engine.forget()
        val picks = runCatching { engine.picks() }
            .onFailure { Log.w(API_TAG, "could not find new music: ${it.message}") }
            .getOrDefault(emptyList())
        return Json.obj(
            JSONObject().put(
                "picks",
                JSONArray(
                    picks.map {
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
            )
        )
    }
}
