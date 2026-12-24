package com.musicd.sharecard

import com.musicd.sharecard.sonos.Household
import com.musicd.sharecard.sonos.SonosSource
import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.Source
import com.musicd.sharecard.source.ZoneRef

/**
 * A source whose rooms answer from a script. Asked about none in particular it
 * volunteers the first that is playing, or else the first that names something.
 */
internal class FakeSource(
    override val name: String,
    private val rooms: Map<String, Playing> = emptyMap(),
    /** Every question throws. */
    private val fail: Boolean = false
) : Source {

    /** The rooms [nowPlaying] was asked about, null standing for "whichever". */
    val askedFor = ArrayList<String?>()

    var started = false
        private set

    override fun start() {
        started = true
    }

    override fun zones(): List<ZoneRef> {
        if (fail) throw RuntimeException("$name is broken")
        return rooms.keys.map { ZoneRef(name, ZoneRef.idFor(name, it), it) }
    }

    override fun nowPlaying(zoneId: String?): Playing? {
        askedFor += zoneId
        if (fail) throw RuntimeException("$name is broken")
        if (zoneId != null) return rooms[zoneId]
        return rooms.values.firstOrNull { it.state.isPlaying }
            ?: rooms.values.firstOrNull { !it.isEmpty }
    }

    override fun artHosts() = listOf("$name.local")
}

/** What [source] says about [zone]. Playing, and describing nothing unless told to. */
internal fun playing(
    source: String,
    zone: String,
    album: String = "",
    artist: String = "",
    track: String = "",
    state: PlayState = PlayState.PLAYING
) = Playing(
    source = source,
    zoneId = ZoneRef.idFor(source, zone),
    zoneName = zone,
    album = album,
    artist = artist,
    track = track,
    state = state
)

/** One look at the house, as [Sources] has it done: the devices known first, and then the others. */
internal fun Source.look() {
    askKnown()
    search(pressed = false)
}

internal fun Household.look() = SonosSource(this).look()
