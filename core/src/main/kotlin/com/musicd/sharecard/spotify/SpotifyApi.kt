package com.musicd.sharecard.spotify

import com.musicd.sharecard.Log
import com.musicd.sharecard.str
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Requests to Spotify's Web API. Whatever it will not do is thrown as a [SpotifyRefused]. */
internal class SpotifyApi(
    private val http: OkHttpClient,
    private val signIn: SpotifySignIn,
    private val base: String,
    /** The longest wait worth sitting out when Spotify asks for one. */
    private val patienceS: Long = PATIENCE_S,
    /** One for all that ask: Spotify counts them together. */
    private val traffic: SpotifyTraffic = SpotifyTraffic(),
    private val pause: (Long) -> Unit = Thread::sleep
) {

    /** Null when Spotify has nothing to say, which is how it answers "nothing is playing". */
    fun get(path: String): JSONObject? = send("GET", path, null).ifEmpty { null }?.let { read(it, ::JSONObject) }

    fun list(path: String): JSONArray = read(send("GET", path, null), ::JSONArray)

    private fun <T> read(answer: String, parse: (String) -> T): T =
        runCatching { parse(answer) }.getOrElse { throw SpotifyRefused("Spotify's answer could not be read.") }

    fun put(path: String, body: JSONObject? = null) {
        send("PUT", path, body?.toString().orEmpty())
    }

    fun delete(path: String) {
        send("DELETE", path, "")
    }

    fun post(path: String) {
        send("POST", path, "")
    }

    /** Asked twice at most: once more with a new token, or after a short break that Spotify asked for. */
    private fun send(method: String, path: String, body: String?): String {
        sitOut(path)
        val first = once(method, path, body, signIn.token())
        val again = when {
            first.code == UNAUTHORISED -> once(method, path, body, signIn.token(fresh = true))
            first.code == TOO_MANY && first.reason != USED_UP -> {
                sitOut(path)
                once(method, path, body, signIn.token())
            }
            else -> first
        }
        if (again.code in OK) return again.body
        throw refusal(again, path)
    }

    /** Waits as long as Spotify asked for, and where that is long nothing is sent at all. */
    private fun sitOut(path: String) {
        val left = traffic.breakMs(path)
        if (left > patienceS * 1000) throw SpotifyRefused(tooOften(left))
        if (left > 0) pause(left)
    }

    private class Answer(val code: Int, val body: String) {
        private val error = runCatching { JSONObject(body).getJSONObject("error") }.getOrDefault(JSONObject())
        val said = error.str("message")
        val reason = error.str("reason")
    }

    private fun once(method: String, path: String, body: String?, token: String): Answer {
        val request = Request.Builder().url(base + path)
            .header("Authorization", "Bearer $token")
            .method(method, body?.toRequestBody(JSON))
            .build()
        traffic.sent()
        try {
            return http.newCall(request).execute().use { read(it, path) }
        } catch (e: IOException) {
            Log.w(TAG, "$method $path was not answered: ${e.message}")
            throw SpotifyRefused(SpotifySignIn.NO_ANSWER, isPassing = true)
        }
    }

    private fun read(response: Response, path: String): Answer {
        val answer = Answer(response.code, response.body?.string().orEmpty())
        if (answer.code == TOO_MANY) {
            traffic.refused(path, response.header("Retry-After")?.toLongOrNull() ?: 0, answer.reason == USED_UP)
        }
        return answer
    }

    private fun refusal(answer: Answer, path: String): SpotifyRefused {
        val (said, reason) = answer.said to answer.reason
        Log.w(TAG, "refused: HTTP ${answer.code} $reason $said")
        return SpotifyRefused(
            when {
                answer.code == UNAUTHORISED -> SpotifySignIn.AGAIN
                reason == "PREMIUM_REQUIRED" -> "Spotify only does this with Premium."
                reason == "NO_ACTIVE_DEVICE" -> NOTHING_ON
                answer.code == TOO_MANY -> tooOften(traffic.breakMs(path))
                said.isNotEmpty() -> "Spotify refused: $said"
                else -> "Spotify could not do that (HTTP ${answer.code})."
            },
            isPassing = answer.code >= ITS_FAULT
        )
    }

    private fun tooOften(leftMs: Long) =
        "Spotify has been asked too often. Try again in ${SpotifyTraffic.inWords(leftMs)}."

    companion object {
        private const val TAG = "Spotify"
        const val NOTHING_ON = "Spotify is not playing a song. Start an album there first."

        private val JSON = "application/json".toMediaType()
        private val OK = 200..299
        private const val UNAUTHORISED = 401
        private const val TOO_MANY = 429

        /** Its reason when it is not about a moment, but about all that was asked for in a longer time. */
        private const val USED_UP = "QUOTA_EXCEEDED"
        private const val ITS_FAULT = 500

        /** For somebody who has pressed a button and looks at it. */
        private const val PATIENCE_S = 10L
    }
}
