package com.musicd.sharecard.api

import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.spotify.AddWhen
import com.musicd.sharecard.spotify.Spotify
import com.musicd.sharecard.spotify.SpotifyRefused
import com.musicd.sharecard.str
import org.json.JSONObject

/** Connecting Spotify and choosing how it is added to. The adding itself is [QueueRoutes]. */
internal class SpotifyRoutes(private val spotify: Spotify?, private val access: Access) {

    /** Never the token, nor the Client ID: the page only has to know that there is one. */
    fun read(request: Request): Response {
        val state = spotify?.state
        return Json.obj(
            JSONObject()
                .put("connected", spotify?.connected == true)
                // Spotify sends the browser back to 127.0.0.1, which on any other device is that device.
                .put("onDevice", access.isLoopback(request.remoteAddress))
                .put("returnTo", spotify?.returnTo?.invoke().orEmpty())
                .put("hasClientId", !state?.clientId.isNullOrEmpty())
                .put("library", spotify?.library?.isAllowed == true)
                .put("addWhen", (state?.addWhen ?: AddWhen.NOW).wire)
                .put("waiting", Json.array(state?.waiting.orEmpty().map {
                    JSONObject().put("album", it.album).put("artist", it.artist)
                }))
        )
    }

    /** One change at a time: how to add, letting go of what waits, or disconnecting. */
    fun change(request: Request): Response = with(request) { spotify ->
        val body = Json.body(request)
        when {
            body.has("addWhen") -> {
                val chosen = AddWhen.of(body.str("addWhen")) ?: return@with Json.error(400, "There is no such way.")
                spotify.choose(chosen)
            }
            body.str("do") == "forget" -> spotify.forgetWaiting()
            body.str("do") == "disconnect" -> spotify.disconnect()
            else -> return@with Json.error(400, "Nothing to change was named.")
        }
        read(request)
    }

    fun signIn(request: Request): Response = with(request) { spotify ->
        val typed = Json.body(request).str("clientId").trim().ifEmpty { spotify.state.clientId }
        if (!CLIENT_ID.matches(typed)) {
            val where = "It is 32 letters and numbers, on your app's page at Spotify."
            return@with Json.error(400, "That is not a Client ID. $where")
        }
        Json.obj(JSONObject().put("url", spotify.beginSignIn(typed)))
    }

    /** What the page at /spotify was opened with, sent on by it: a GET changes nothing here. */
    fun signedIn(request: Request): Response = with(request) { spotify ->
        val body = Json.body(request)
        if (body.str("code").isEmpty()) return@with Json.error(400, "Spotify was not connected: ${reason(body)}")
        spotify.finishSignIn(body.str("code"), body.str("state"))
        read(request)
    }

    private fun reason(body: JSONObject): String =
        if (body.str("error") == "access_denied") "you did not allow it." else body.str("error", "it gave no reason.")

    private fun with(request: Request, answer: (Spotify) -> Response): Response {
        if (!access.isLoopback(request.remoteAddress)) {
            return Json.error(403, "Do that on the phone running Share Card.")
        }
        val spotify = spotify ?: return Json.error(501, "Spotify is not available here.")
        return try {
            answer(spotify)
        } catch (e: SpotifyRefused) {
            Json.error(400, e.why)
        }
    }

    private companion object {
        val CLIENT_ID = Regex("[0-9A-Za-z]{20,64}")
    }
}
