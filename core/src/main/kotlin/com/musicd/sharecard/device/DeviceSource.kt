package com.musicd.sharecard.device

import com.musicd.sharecard.Log
import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.Source
import com.musicd.sharecard.source.ZoneRef
import com.musicd.sharecard.source.WHOLE_RECORD
import com.musicd.sharecard.source.quality

/**
 * The phone itself, as a room.
 *
 * Every other source asks the network, so none of them can see music playing to
 * this device's own speaker or headphones. The sessions are read by [DeviceAudio].
 *
 * There is one zone however many apps hold a session, and [quality] chooses
 * between them. Reading is one in-process call, so there is nothing to start, to
 * discover or to cache.
 */
class DeviceSource(
    private val audio: DeviceAudio,
    /**
     * Whether "This device" is switched on in Settings. Read only by
     * [needsAccess], so nobody is told about a permission for a room they never
     * asked for.
     */
    private val isEnabled: () -> Boolean = { false }
) : Source {

    override val name: String = NAME

    /**
     * Listed even while permission is refused, or there would be nothing in
     * Settings to switch on and nothing to explain why it is silent.
     */
    override fun zones(): List<ZoneRef> =
        if (read().access == DeviceAudio.Access.UNSUPPORTED) emptyList() else listOf(ZONE)

    override fun nowPlaying(zoneId: String?): Playing? {
        if (zoneId != null && zoneId != RAW) return null
        val report = read()
        if (report.access != DeviceAudio.Access.GRANTED) return null
        return best(report.sessions)
    }

    /**
     * Music coming out of this phone right now, or null.
     *
     * Narrower than [nowPlaying], because it outranks the whole house: playing
     * only, not steering another device, and naming at least an album or an
     * artist.
     */
    override fun here(): Playing? {
        val report = read()
        Log.d(NAME, DeviceAudio.summary(report))
        if (report.access != DeviceAudio.Access.GRANTED) return null
        return best(report.sessions.filterNot { it.remote })
            ?.takeIf { it.state.isPlaying && quality(it) >= 1 }
    }

    /**
     * The record a music app here is playing on a speaker. Nothing when this phone is making a
     * sound itself, and nothing half described: the rooms are asked next and may know better.
     */
    override fun elsewhere(): Playing? {
        val report = read()
        if (report.access != DeviceAudio.Access.GRANTED) return null
        val (steering, own) = report.sessions.partition { it.remote }
        if (own.map(::playing).any { it.state.isPlaying && quality(it) >= 1 }) return null
        return best(steering)?.takeIf { it.state.isPlaying && quality(it) == WHOLE_RECORD }
    }

    /** Switched on, and refused by Android. [notice] is written in terms of this. */
    override fun needsAccess(): Boolean =
        read().access == DeviceAudio.Access.DENIED && isEnabled()

    /**
     * Which session is on the card: playing beats paused, this device beats an app
     * steering another one, then [quality], then Android's own order.
     *
     * A session that describes nothing is dropped, since it would draw a blank
     * card.
     */
    internal fun best(sessions: List<DeviceAudio.Session>): Playing? =
        sessions.map { it to playing(it) }
            .filter { (_, playing) -> quality(playing) >= 0 }
            .withIndex()
            .minWithOrNull(
                compareBy(
                    { if (it.value.second.state.isPlaying) 0 else 1 },
                    { if (it.value.first.remote) 1 else 0 },
                    { -quality(it.value.second) },
                    { it.index }
                )
            )
            ?.value?.second

    /**
     * Empty, and must stay so. A session's art is on a public CDN, which the
     * proxy allows anyway; another app's metadata must not widen what it fetches.
     */
    override fun artHosts(): Collection<String> = emptyList()

    /** Which session won. The sessions themselves are listed by [DeviceAudio]. */
    override fun diagnostics(): List<String> {
        val report = read()
        return when (report.access) {
            DeviceAudio.Access.UNSUPPORTED -> listOf(
                "this device has no media sessions to read, so there is no zone here"
            )
            DeviceAudio.Access.DENIED -> listOf(
                "notification access is not granted, so this room can answer nothing",
                "see \"Playing on this device\" below for how to grant it"
            )
            DeviceAudio.Access.GRANTED -> {
                val chosen = best(report.sessions)
                listOf(
                    "${report.sessions.size} app(s) holding a session" +
                        " — listed under \"Playing on this device\"",
                    if (chosen == null) {
                        "none of them describes a record, so this room says nothing"
                    } else {
                        "chose ${chosen.state}: ${chosen.artist} / ${chosen.album}" +
                            " (art: ${if (chosen.artUrl.isEmpty()) "none this app can fetch" else chosen.artUrl})"
                    }
                )
            }
        }
    }

    /** Only once somebody has asked for this room. */
    override fun notice(): String? =
        if (needsAccess()) {
            "\"This device\" is switched on, but Android has not given this app " +
                "notification access, so it cannot see what your music apps are playing. " +
                "Settings → Apps → Special app access → Notification access. If that " +
                "toggle refuses, allow restricted settings for this app and try it again."
        } else {
            null
        }

    internal companion object {

        /** Reads as "via Android" on the card, and prefixes ids with `android:`. */
        const val NAME = "Android"

        /** One device, one room, one id. */
        const val RAW = "this"

        val ZONE_ID: String = ZoneRef.idFor(NAME, RAW)

        const val ZONE_NAME = "This device"

        val ZONE = ZoneRef(NAME, ZONE_ID, ZONE_NAME)

        /** One session as a record. */
        internal fun playing(session: DeviceAudio.Session): Playing = Playing(
            source = NAME,
            zoneId = ZONE_ID,
            zoneName = ZONE_NAME,
            album = session.album.trim(),
            artist = session.artist.trim(),
            track = session.title.trim(),
            state = state(session.state),
            artUrl = artUrl(session.artUri.trim()),
            service = SERVICES[session.packageName].orEmpty()
        )

        /** The music apps this app knows by name, by what Android calls them. */
        private val SERVICES =
            mapOf("com.qobuz.music" to "qobuz", "com.aspiro.tidal" to "tidal", "com.spotify.music" to SPOTIFY)

        /** Spotify's id, as `StreamingLinks` has it. */
        const val SPOTIFY = "spotify"

        /**
         * A cover the proxy can fetch, or nothing.
         *
         * An http(s) uri is carried through. Spotify gives a `content://` that
         * only Spotify can read, but the 40-character id in it is also the name
         * of the picture on Spotify's CDN. The id is taken from the uri and the
         * host never is, or any app on the phone could choose a host for this one
         * to fetch from.
         */
        internal fun artUrl(uri: String): String {
            if (uri.startsWith("https://") || uri.startsWith("http://")) return uri
            if (!uri.startsWith(SPOTIFY_ART)) return ""
            val id = hexRun(uri, SPOTIFY_ART_ID_LENGTH) ?: return ""
            return "https://i.scdn.co/image/" + id
        }

        /** The start of Spotify's own media authority. */
        const val SPOTIFY_ART = "content://com.spotify."

        const val SPOTIFY_ART_ID_LENGTH = 40

        /**
         * The first run of exactly [length] lowercase hex characters, or null. A
         * longer run is something else, not a padded id.
         */
        internal fun hexRun(text: String, length: Int): String? {
            var start = -1
            for (i in text.indices) {
                val hex = text[i].isDigit() || text[i] in 'a'..'f'
                if (hex) {
                    if (start < 0) start = i
                } else {
                    if (start >= 0 && i - start == length) return text.substring(start, i)
                    start = -1
                }
            }
            if (start >= 0 && text.length - start == length) return text.substring(start)
            return null
        }

        /**
         * Android's state name as this app's. Buffering is loading in order to
         * play, so it counts as playing.
         */
        internal fun state(name: String): PlayState = when (name.trim().uppercase()) {
            "PLAYING", "BUFFERING" -> PlayState.PLAYING
            "PAUSED" -> PlayState.PAUSED
            "STOPPED", "NONE" -> PlayState.STOPPED
            else -> PlayState.UNKNOWN
        }
    }

    private fun read(): DeviceAudio.Report = audio.report()
}
