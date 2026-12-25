package com.musicd.sharecard.spotify

import com.musicd.sharecard.Log
import com.musicd.sharecard.bool
import com.musicd.sharecard.library.replaceWith
import com.musicd.sharecard.library.unread
import com.musicd.sharecard.str
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** When a record joins what Spotify is playing. The page sends [wire]. */
enum class AddWhen(val wire: String) {
    /** At once, by starting Spotify's list again from the same second. */
    NOW("now"),

    /** When the last song starts, which stops nothing but has to be waited for. */
    LAST_SONG("last");

    companion object {
        fun of(wire: String): AddWhen? = entries.firstOrNull { it.wire == wire }
    }
}

/** A record as Spotify has it: the addresses of its songs, in order. */
data class Record(val album: String, val artist: String, val songs: List<String>, val askedAt: Long = 0)

/**
 * The songs this app last gave Spotify, starting with the one that was playing. Spotify does
 * not say what follows a list it was given, so it has to be remembered here.
 */
data class LinedUp(
    val songs: List<String> = emptyList(),
    /** In Spotify's own queue, where a song added goes behind those already there. */
    val queued: Boolean = false,
    val at: Long = 0
)

/** Everything kept about Spotify between runs. */
data class SpotifyState(
    val clientId: String = "",
    /** A credential: whoever has it can use this person's Spotify. */
    val refreshToken: String = "",
    /** What the person allowed when they signed in, in Spotify's words. */
    val scope: String = "",
    val addWhen: AddWhen = AddWhen.NOW,
    val linedUp: LinedUp = LinedUp(),
    val waiting: List<Record> = emptyList()
) {

    /**
     * Without what is too old to mean anything at [now]: a record asked for last night is not
     * wanted after this morning's album, and what was lined up then has been played.
     */
    fun freshAt(now: Long): SpotifyState = copy(
        linedUp = linedUp.takeIf { now - it.at < maxOf(KEPT_MS, it.songs.size * SONG_MS) } ?: LinedUp(),
        waiting = waiting.filter { now - it.askedAt < KEPT_MS }
    )

    private companion object {
        const val KEPT_MS = 6 * 60 * 60 * 1000L

        /** A list of hundreds of songs plays for longer than that. */
        const val SONG_MS = 5 * 60 * 1000L
    }
}

/** Where [SpotifyState] is kept. No route reads the token out of it. */
interface SpotifyStore {

    fun read(): SpotifyState

    fun change(edit: (SpotifyState) -> SpotifyState): SpotifyState

    companion object {
        fun inMemory(start: SpotifyState = SpotifyState()): SpotifyStore = object : SpotifyStore {
            private var held = start

            @Synchronized
            override fun read() = held

            @Synchronized
            override fun change(edit: (SpotifyState) -> SpotifyState) = edit(held).also { held = it }
        }
    }
}

/** [SpotifyStore] as one small JSON file. One that cannot be read costs a new sign-in and nothing else. */
open class FileSpotifyStore(private val file: File) : SpotifyStore {

    private var held: SpotifyState? = null

    @Synchronized
    override fun read(): SpotifyState = held ?: load().also { held = it }

    @Synchronized
    override fun change(edit: (SpotifyState) -> SpotifyState): SpotifyState {
        val next = edit(read())
        held = next
        try {
            file.replaceWith(encode(next).toString())
        } catch (t: Throwable) {
            // It still holds until the app restarts.
            Log.w(TAG, "could not write ${file.name}: $t")
        }
        return next
    }

    private fun load(): SpotifyState = try {
        if (file.isFile) decode(JSONObject(file.readText())) else SpotifyState()
    } catch (t: Throwable) {
        Log.w(TAG, "${file.unread(t)}, so Spotify has to be connected again")
        SpotifyState()
    }

    private companion object {
        const val TAG = "Spotify"

        fun encode(state: SpotifyState): JSONObject = JSONObject()
            .put("clientId", state.clientId)
            .put("refreshToken", state.refreshToken)
            .put("scope", state.scope)
            .put("addWhen", state.addWhen.wire)
            .put("linedUp", JSONArray(state.linedUp.songs))
            .put("queued", state.linedUp.queued)
            .put("linedUpAt", state.linedUp.at)
            .put("waiting", JSONArray(state.waiting.map {
                JSONObject().put("album", it.album).put("artist", it.artist)
                    .put("songs", JSONArray(it.songs)).put("askedAt", it.askedAt)
            }))

        fun decode(json: JSONObject) = SpotifyState(
            clientId = json.str("clientId"),
            refreshToken = json.str("refreshToken"),
            scope = json.str("scope"),
            addWhen = AddWhen.of(json.str("addWhen")) ?: AddWhen.NOW,
            linedUp = LinedUp(
                strings(json.optJSONArray("linedUp")), json.bool("queued"), json.optLong("linedUpAt")
            ),
            waiting = objects(json.optJSONArray("waiting")).map {
                Record(it.str("album"), it.str("artist"), strings(it.optJSONArray("songs")), it.optLong("askedAt"))
            }
        )

        fun strings(array: JSONArray?): List<String> =
            (0 until (array?.length() ?: 0)).mapNotNull { array?.opt(it) as? String }
    }
}

/** The objects in an array, and nothing else that may be among them. */
internal fun objects(array: JSONArray?): List<JSONObject> =
    (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
