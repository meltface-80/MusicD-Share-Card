package com.musicd.sharecard.spotify

import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.meta.StreamingLinks
import com.musicd.sharecard.source.KnownAddresses
import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.Source
import com.musicd.sharecard.source.ZoneRef

/**
 * What the person's own Spotify is open on, as rooms.
 *
 * A music player that runs Spotify's app answers nobody on the network, and Spotify knows what
 * it plays. A room is known by its name: Spotify's own ids change, and one that was switched on
 * would be lost with them.
 */
internal class SpotifySource(
    private val spotify: Spotify,
    /** Keeps the names, so that a room is there before Spotify has been asked. */
    private val known: KnownAddresses = KnownAddresses.none(NAME),
    private val clock: () -> Long = System::currentTimeMillis,
    /** Whether a room of Spotify's is switched on. Without one Spotify is not asked what it plays. */
    private val isWanted: () -> Boolean = { true }
) : Source {

    override val name: String = NAME

    @Volatile
    private var devices: List<Device> = emptyList()

    /** When Spotify last did not say what it plays. The other rooms are not asked about after that. */
    private var failedAt: Long? = null

    private val notes = AttemptLog(MAX_NOTES, "Spotify")

    /** Nobody is asked: Spotify is not in the house, and the rest of it does not wait for that. */
    override fun askKnown() {
        if (devices.isEmpty()) devices = known.read().map { Device(it, "", active = false) }
    }

    /** Kept as they were when Spotify does not answer. */
    override fun search(pressed: Boolean) {
        if (!spotify.connected) return
        try {
            devices = spotify.player.devices().distinctBy { it.name }
            known.keep(devices.map { it.name })
            notes.note("open on ${devices.size} device(s)")
        } catch (e: SpotifyRefused) {
            notes.note("the devices are not known: ${e.why}")
        }
    }

    override fun zones(): List<ZoneRef> =
        if (!spotify.connected) emptyList()
        else devices.map { ZoneRef(NAME, ZoneRef.idFor(NAME, it.name), it.name, listOf(it.name)) }

    override fun nowPlaying(zoneId: String?): Playing? {
        if (!spotify.connected || !isWanted()) return null
        val on = playing()?.takeIf { zoneId == null || it.device.name == zoneId } ?: return null
        return on.asPlaying()
    }

    @Synchronized
    private fun playing(): OnDevice? {
        if (failedAt?.let { clock() - it < SAME_MOMENT_MS } == true) return null
        return try {
            spotify.player.recent().on
        } catch (e: SpotifyRefused) {
            notes.note("what is playing is not known: ${e.why}")
            failedAt = clock()
            null
        }
    }

    override fun diagnostics(): List<String> {
        if (!spotify.connected) return listOf("not connected, so there are no rooms from it")
        val rooms = devices.map {
            it.name + (if (it.kind.isEmpty()) "" else " (${it.kind})") + (if (it.active) ", the active one" else "")
        }
        return rooms.ifEmpty { listOf("open on nothing") } + notes.all()
    }

    companion object {
        const val NAME = "Spotify"

        /** A song on one of its devices, as what a room plays. */
        fun OnDevice.asPlaying() = Playing(
            source = NAME,
            zoneId = ZoneRef.idFor(NAME, device.name),
            zoneName = device.name,
            album = album,
            artist = artist,
            track = track,
            state = if (playing) PlayState.PLAYING else PlayState.PAUSED,
            artUrl = artUrl,
            service = StreamingLinks.SPOTIFY
        )

        private const val MAX_NOTES = 6
        private const val SAME_MOMENT_MS = 2_000L
    }
}
