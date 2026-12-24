package com.musicd.sharecard.source

import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.SoundQuality

/**
 * Something that can say what is playing: Roon, Lyrion, Sonos, a UPnP renderer,
 * the phone itself.
 *
 * Sources are peers, and each resolves its own protocol's quirks. The best answer
 * comes from whoever holds the record: when Roon plays to a speaker, the speaker
 * sees only a stream.
 */
interface Source : Searched {

    /** Also the prefix of its zone ids. */
    override val name: String

    /** Begins whatever long-lived work this source needs. Called once. */
    fun start() {}

    fun stop() {}

    /** Every room this source knows of now. Neither this nor [nowPlaying] looks for devices. */
    fun zones(): List<ZoneRef>

    /**
     * What is playing. [zoneId] is one of this source's own ids without its prefix,
     * and is a lock; null means "whichever of yours is playing".
     */
    fun nowPlaying(zoneId: String?): Playing?

    /** LAN hosts the art proxy may fetch this source's covers from. */
    fun artHosts(): Collection<String> = emptyList()

    /** What this source found and what it did not, for the diagnostics page. */
    fun diagnostics(): List<String> = emptyList()

    /** One sentence the user must act on, or null. */
    fun notice(): String? = null

    /**
     * What the device running this app is playing out of itself, or null. Must open
     * no socket: its value is being there before anybody else has been asked.
     */
    fun here(): Playing? = null

    /**
     * What an app on this device is playing out of something else, such as a speaker, or null.
     * The app knows the record, and only the rooms know which of them it is in. Opens no socket.
     */
    fun elsewhere(): Playing? = null

    /**
     * Switched on, and waiting for a permission only the person holding the device
     * can give. Lets the page there offer a button beside the [notice].
     */
    fun needsAccess(): Boolean = false
}

/**
 * How much of a record an answer describes, or -1 for nothing at all.
 *
 * Answers are ranked by this rather than by who gave them: two sources can see
 * one room, and the one reporting an album and an artist beats the one reporting
 * a session id.
 */
internal fun quality(playing: Playing): Int = when {
    playing.album.isNotEmpty() && playing.artist.isNotEmpty() -> WHOLE_RECORD
    playing.artist.isNotEmpty() -> 2
    playing.album.isNotEmpty() -> 1
    playing.track.isNotEmpty() -> 0
    else -> -1
}

/** The [quality] of an answer with both an album and an artist. */
internal const val WHOLE_RECORD = 3

/** Whether two answers are about one record, which one of them may name more fully. */
internal fun isSameRecord(a: Playing, b: Playing): Boolean =
    Normalize.namesOverlap(a.artist, b.artist) &&
        if (a.album.isEmpty() || b.album.isEmpty()) Normalize.namesOverlap(a.track, b.track)
        else Normalize.namesOverlap(a.album, b.album)

/** The same answer without the edition or the sound quality an app wrote beside a name. */
internal fun Playing.plainlyNamed(): Playing = copy(
    album = Normalize.albumName(album),
    artist = SoundQuality.strip(artist),
    track = SoundQuality.strip(track)
)

/** One room a card can be about, named uniquely across sources. */
data class ZoneRef(
    val source: String,
    /** Prefixed with its source: "roon:16018…", "sonos:RINCON_…". */
    val id: String,
    val name: String,
    /** The rooms this zone covers, when it spans several. */
    val rooms: List<String> = emptyList()
) {
    companion object {
        /** Ids are prefixed so two sources cannot collide on one. */
        fun idFor(source: String, raw: String): String = "${source.lowercase()}:$raw"

        /** The source half of an id, or null when it carries no prefix. */
        fun sourceOf(id: String): String? =
            id.substringBefore(':', "").takeIf { it.isNotEmpty() && it != id }

        /** The source's own id. Split at the first colon: a MAC address has more. */
        fun rawOf(id: String): String = id.substringAfter(':', id)
    }
}

enum class PlayState { PLAYING, PAUSED, STOPPED, UNKNOWN;

    val isPlaying: Boolean get() = this == PLAYING
}

/** A record as the card needs it, with every source's quirks already resolved. */
data class Playing(
    val source: String,
    val zoneId: String,
    val zoneName: String,
    val album: String,
    val artist: String,
    val track: String = "",
    val state: PlayState = PlayState.UNKNOWN,
    /** Live radio rather than a record: there is no album to look up. */
    val isStream: Boolean = false,
    /** An absolute URL for the art proxy, or empty when there is no cover. */
    val artUrl: String = "",
    /** The streaming service's id, as in `StreamingLinks`, or empty when nothing says. */
    val service: String = ""
) {
    /** Nothing worth drawing a card about. */
    val isEmpty: Boolean get() = album.isEmpty() && artist.isEmpty() && track.isEmpty()
}
