package com.musicd.sharecard.spotify

import com.musicd.sharecard.device.Hearing
import com.musicd.sharecard.device.VolumeWatch
import com.musicd.sharecard.device.VolumeWatch.Level
import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.meta.StreamingLinks

/**
 * How loud Spotify's player is, as this phone tells it. The keys of the phone turn the player that
 * its Spotify is steering, wherever that is, and Spotify is not asked about any of it.
 */
internal class Loudness(watch: VolumeWatch, private val player: SpotifyPlayer) {

    private val notes = AttemptLog(MAX_NOTES, "Volume")

    @Volatile private var level: Level? = null

    private val hearing = Hearing<Level>({ watch.start(StreamingLinks.SPOTIFY_APP, it) }) { now ->
        val isNews = level != now
        level = now
        if (isNews) notes.note(inWords(now))
        isNews
    }

    fun attempts(): List<String> = notes.all()

    /** Waits until it is turned up or down, as [Hearing] does. */
    fun after(have: Int?, waitMs: Long): Hearing.Count = hearing.after(have, waitMs)

    /**
     * Out of a hundred, or null where the phone does not know. When its Spotify plays here itself,
     * that says nothing about a player that is not a phone.
     */
    fun now(): Int? {
        val device = player.device ?: return null
        return level?.takeIf { it.isElsewhere || device.isPhone }?.percent(player.volume)
    }

    /** Whether the phone told, and of whose volume, is all there is to go by when the slider stands still. */
    private fun inWords(told: Level) =
        "the phone says ${told.step} of ${told.steps} ${if (told.isElsewhere) "elsewhere" else "here"}, " +
            "and Spotify is on ${player.device?.name ?: "nothing"}: ${now() ?: "not its volume"}"

    private companion object {
        const val MAX_NOTES = 8
    }
}
