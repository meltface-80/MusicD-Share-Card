package com.musicd.sharecard.sonos

import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.StreamHosts
import com.musicd.sharecard.source.Source
import com.musicd.sharecard.source.ZoneRef

/**
 * Sonos as a [Source], over [Household].
 *
 * Right for anything the speakers stream themselves: Spotify Connect, a Sonos
 * playlist, radio. When Roon is playing to a speaker, Roon knows the record and
 * the speaker has only a session id.
 */
class SonosSource(private val household: Household) : Source {

    /** Whoever is streaming into these speakers may serve the cover too. */
    private val streamHosts = StreamHosts()

    override val name: String = NAME

    override fun start() {
        // Discovery waits for the first question, so nothing is scanned at boot.
    }

    override fun refresh() {
        household.refresh(force = true)
    }

    override fun zones(): List<ZoneRef> {
        household.refresh()
        return household.groups().map { group ->
            ZoneRef(
                source = name,
                id = ZoneRef.idFor(name, group.uid),
                name = group.displayName,
                rooms = group.roomNames
            )
        }
    }

    override fun nowPlaying(zoneId: String?): Playing? {
        household.refresh()
        // A named group is a lock; only an unnamed question walks the ladder.
        val state = if (zoneId != null) household.inGroup(zoneId)
        else household.nowPlaying(null)
        return playingOf(state ?: return null)
    }

    internal fun playingOf(state: ZoneState): Playing? {
        val np = state.nowPlaying
        // From the transport and never from the art URL: a host has to be seen
        // carrying the audio before it may serve a picture.
        streamHosts.remember(np.uri)
        // The only metadata some radio streams ever send.
        val announced = if (np.artist.isEmpty() && np.streamContent.isNotEmpty()) {
            Didl.splitStreamContent(np.streamContent)
        } else {
            null
        }
        val album = np.displayAlbum.ifEmpty { announced?.second.orEmpty() }
        val artist = np.displayArtist.ifEmpty { announced?.first.orEmpty() }
        val track = np.track.ifEmpty { announced?.second.orEmpty() }

        return Playing(
            source = name,
            zoneId = ZoneRef.idFor(name, state.group.uid),
            zoneName = state.group.displayName,
            album = album,
            artist = artist,
            // Roon streaming here reports a session id as the title.
            track = if (Didl.looksLikeStreamId(track)) "" else track,
            state = when (state.state) {
                TransportState.PLAYING -> PlayState.PLAYING
                TransportState.PAUSED -> PlayState.PAUSED
                TransportState.STOPPED -> PlayState.STOPPED
                else -> PlayState.UNKNOWN
            },
            isStream = state.isStream,
            artUrl = Didl.absoluteArt(np.artUri, state.group.coordinator.baseUrl)
        )
    }

    /**
     * The speakers, which serve their own `/getaa` art, and any server streaming
     * into them. See [StreamHosts].
     */
    override fun artHosts(): Collection<String> = household.knownHosts + streamHosts.hosts()

    override fun diagnostics(): List<String> {
        val lines = ArrayList<String>()
        lines += "reachable: ${household.reachable}"
        lines += household.lastDiscovery
        lines += "addresses: ${household.knownHosts}"
        if (household.lastTopologyErrors.isNotEmpty()) {
            lines += household.lastTopologyErrors.map { "error: $it" }
        }
        for (group in household.groups()) {
            val state = household.stateOf(group)
            lines += "  ${group.displayName} (${group.coordinator.ip}) — " +
                (state?.state?.name ?: "no answer")
        }
        return lines
    }

    companion object {
        const val NAME = "Sonos"
    }
}
