package com.musicd.sharecard.roon

import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.Source
import com.musicd.sharecard.source.ZoneRef
import java.net.URI

/**
 * Roon as a source of cards.
 *
 * Roon is asked itself because a speaker it plays to does not know the record: a Sonos
 * is given a session id where the title should be, and no album, artist or cover.
 */
class RoonSource(private val client: RoonClient) : Source {

    override val name: String = NAME

    override fun start() = client.start()

    override fun stop() = client.stop()

    /** The connection to a Core known from before is made as the app starts, and the rooms come with it. */
    override fun askKnown() {
        if (client.knowsACore) client.awaitRooms(KNOWN_CORE_MS)
    }

    /** Roon is searched for when the app starts, and again only when somebody asks for it. */
    override fun search(pressed: Boolean) {
        if (pressed) client.rediscover()
        client.awaitRooms(NEW_CORE_MS)
    }

    override fun zones(): List<ZoneRef> = client.zones().map { zone ->
        ZoneRef(
            source = name,
            id = ZoneRef.idFor(name, zone.zoneId),
            name = zone.displayName,
            rooms = listOf(zone.displayName)
        )
    }

    override fun nowPlaying(zoneId: String?): Playing? {
        val zone = if (zoneId != null) {
            client.zone(zoneId) ?: return null
        } else {
            client.zones().firstOrNull { it.isPlaying }
                ?: client.zones().firstOrNull { it.nowPlaying != null }
                ?: return null
        }
        return playingOf(zone)
    }

    internal fun playingOf(zone: Zone): Playing? {
        val np = zone.nowPlaying ?: return null
        return Playing(
            source = name,
            zoneId = ZoneRef.idFor(name, zone.zoneId),
            zoneName = zone.displayName,
            album = np.line3,
            artist = np.line2,
            track = np.line1,
            state = when (zone.state) {
                "playing" -> PlayState.PLAYING
                "paused" -> PlayState.PAUSED
                "stopped" -> PlayState.STOPPED
                else -> PlayState.UNKNOWN
            },
            // Roon reports a live stream as a record, with nothing to tell them apart.
            isStream = false,
            artUrl = np.imageKey?.let { client.imageUrl(it) }.orEmpty()
        )
    }

    /**
     * What the user has to do about Roon, in one sentence.
     *
     * It speaks only when a Core is really there. Most people do not run Roon, and must
     * not be told that it is missing.
     */
    override fun notice(): String? = when (client.status.stage) {
        RoonStage.AWAITING_APPROVAL ->
            "Roon found. Enable \u201CMusicD Share Card\u201D in Roon \u2192 Settings \u2192 " +
                "Extensions, then press refresh."
        RoonStage.ERROR ->
            "Roon: " + (client.status.detail ?: "not connected") + "."
        RoonStage.ABSENT, RoonStage.DISCOVERING, RoonStage.CONNECTING,
        RoonStage.IDLE, RoonStage.PAIRED -> null
    }

    /** The Core's own address, so that the art proxy may fetch from it. */
    override fun artHosts(): Collection<String> =
        listOfNotNull(client.coreHost)

    override fun diagnostics(): List<String> {
        val status = client.status
        val lines = ArrayList<String>()
        lines += "${status.stage}: ${status.detail ?: "—"}"
        status.coreName?.let { lines += "core: $it" }
        client.coreHost?.let { lines += "address: $it" }
        val zones = client.zones()
        lines += "${zones.size} zone(s)"
        for (zone in zones) {
            val np = zone.nowPlaying
            lines += "  ${zone.displayName} — ${zone.state}" +
                if (np != null) ": ${np.line3.ifEmpty { "?" }} / ${np.line2.ifEmpty { "?" }}" else ""
        }
        if (status.stage == RoonStage.AWAITING_APPROVAL) {
            lines += "ACTION NEEDED: enable this extension in Roon → Settings → Extensions"
        }
        return lines
    }

    companion object {
        const val NAME = "Roon"

        /** How long a Core gets to send its rooms: one connected to before, and one just found. */
        private const val KNOWN_CORE_MS = 1_500L
        private const val NEW_CORE_MS = 3_000L

        /** The host half of an image URL, for the art allow-list. */
        internal fun hostOf(url: String): String? =
            runCatching { URI(url).host }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
}
