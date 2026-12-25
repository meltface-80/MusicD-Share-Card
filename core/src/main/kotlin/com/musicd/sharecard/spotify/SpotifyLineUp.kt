package com.musicd.sharecard.spotify

import org.json.JSONArray
import org.json.JSONObject

/** Gives Spotify a list of songs to play, and remembers it: nobody else tells what follows on one. */
internal class SpotifyLineUp(
    private val api: SpotifyApi,
    private val store: SpotifyStore,
    private val clock: () -> Long
) {

    /** The list it was given last, or an empty one when that is too long ago. */
    fun last(): LinedUp = store.read().freshAt(clock()).linedUp

    /**
     * The same second of the same song, with [next] behind it. There is a short break in the sound.
     * Says for the log what was done.
     */
    fun goOn(now: NowOn, next: List<String>): String {
        val at = now.atMs + (clock() - now.readAt)
        val isEnding = next.isNotEmpty() && now.lengthMs > 0 && now.lengthMs - at < ENDING_MS
        val songs = (if (isEnding) next else listOf(now.song.uri) + next).take(MOST)
        play(songs, if (isEnding) 0 else at)
        return "started again at ${at / 1000} s, with ${songs.size} songs"
    }

    fun play(songs: List<String>, atMs: Long = 0) {
        api.put("/me/player/play", JSONObject().put("uris", JSONArray(songs)).put("position_ms", atMs))
        store.change { it.copy(linedUp = LinedUp(songs, at = clock())) }
    }

    private companion object {
        /** So near its end a song would be over before Spotify had started it again. */
        const val ENDING_MS = 2_000

        /** Spotify names no limit. This is more than a day of music. */
        const val MOST = 500
    }
}
