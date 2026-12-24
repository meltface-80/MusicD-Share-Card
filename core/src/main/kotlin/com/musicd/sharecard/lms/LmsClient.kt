package com.musicd.sharecard.lms

import com.musicd.sharecard.Log
import com.musicd.sharecard.str
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lyrion Music Server over JSON-RPC. Everything goes to `POST /jsonrpc.js` as
 *
 *     {"id":1,"method":"slim.request","params":[<player>,[<command>,<args>…]]}
 *
 * where `<player>` is a player's MAC address, or empty to ask the server itself,
 * and the answer is under `result`.
 *
 * The shapes come from the documentation rather than from a real server, so
 * every field is looked for leniently and [LmsSource.diagnostics] says what was
 * asked and answered.
 */
class LmsClient(private val http: OkHttpClient) {

    /** One player, as the picker needs it. */
    data class Player(val id: String, val name: String, val connected: Boolean)

    /**
     * Asks one question and hands back `result`, or null however it failed. The
     * reason is logged.
     */
    fun request(base: String, player: String, command: List<Any>): JSONObject? {
        val body = JSONObject()
            .put("id", 1)
            .put("method", "slim.request")
            .put("params", JSONArray().put(player).put(JSONArray(command)))
        return try {
            val call = Request.Builder()
                .url(base.trimEnd('/') + "/jsonrpc.js")
                .post(body.toString().toRequestBody(JSON_TYPE))
                .build()
            http.newCall(call).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "$base answered ${response.code} to ${command.firstOrNull()}")
                    return null
                }
                val text = response.body?.string().orEmpty()
                JSONObject(text).optJSONObject("result")
            }
        } catch (e: Throwable) {
            // Throwable: an Error from one source must not end the request.
            Log.w(TAG, "$base would not answer ${command.firstOrNull()}: ${e.message}")
            null
        }
    }

    fun players(base: String): List<Player> =
        readPlayers(request(base, "", listOf("players", "0", MAX_PLAYERS)))

    /**
     * What one player is doing. `"-"` is Lyrion's word for the track playing now
     * and `1` asks for that one item. [TAGS] decides which fields come back.
     */
    fun status(base: String, player: String): JSONObject? =
        request(base, player, listOf("status", "-", 1, "tags:$TAGS"))

    internal companion object {
        const val TAG = "Lms"

        /** The port of the web interface and of this endpoint. */
        const val DEFAULT_PORT = 9000

        private const val MAX_PLAYERS = 999
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

        /**
         * The fields asked for. An absent one looks exactly like a record that
         * has none, so this asks generously; unknown tags are ignored.
         *
         *   a  artist        l  album         K  artwork_url
         *   c  coverid       J  artwork id    x  remote (a stream, not a file)
         *   d  duration      t  track number  N  a remote stream's own title
         */
        const val TAGS = "aKclJxdtN"

        /**
         * Every player in a `players` answer. Disconnected ones are kept: a
         * player that is asleep is still a room in the house.
         */
        internal fun readPlayers(result: JSONObject?): List<Player> {
            val loop = result?.optJSONArray("players_loop") ?: return emptyList()
            val out = ArrayList<Player>(loop.length())
            for (i in 0 until loop.length()) {
                val row = loop.optJSONObject(i) ?: continue
                val id = row.str("playerid").ifEmpty { row.str("id") }
                if (id.isEmpty()) continue
                out += Player(
                    id = id,
                    name = row.str("name").ifEmpty { id },
                    connected = truthy(row.opt("connected"))
                )
            }
            return out
        }

        /** Lyrion writes booleans as 1 and 0, and `optBoolean` reads 1 as false. */
        internal fun truthy(value: Any?): Boolean = when (value) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> value == "1" || value.equals("true", ignoreCase = true)
            else -> false
        }
    }
}
