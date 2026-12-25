package com.musicd.sharecard.spotify

import com.musicd.sharecard.bool
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.str
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/** Something that Spotify is open on: a phone, a speaker, a music player of its own. */
internal data class Device(
    val name: String,
    val kind: String,
    val active: Boolean,
    /** What a command is sent to. Spotify changes it, so it is never kept. */
    val id: String = "",
    /** Spotify passes no app's commands on to it. */
    val restricted: Boolean = false,
    /** Out of a hundred, or null where only the player itself can change it. */
    val volume: Int? = null
) {

    val isPhone: Boolean get() = kind == "Smartphone" || kind == "Tablet"

    companion object {
        /** Null without a name, which is all that anybody could know it by. */
        fun of(json: JSONObject?): Device? {
            val name = json?.str("name").orEmpty().trim().replace(SPACES, " ").ifEmpty { return null }
            return Device(
                name, json?.str("type").orEmpty(), active = json?.bool("is_active") == true,
                id = json?.str("id").orEmpty(), restricted = json?.bool("is_restricted") == true,
                volume = json?.takeIf { it.bool("supports_volume") }?.optInt("volume_percent", -1)?.takeIf { it >= 0 }
            )
        }

        private val SPACES = Regex("\\s+")
    }
}

/** A song on one of them. */
internal data class OnDevice(
    val device: Device,
    val album: String,
    val artist: String,
    val track: String,
    val playing: Boolean,
    val artUrl: String,
    /** The song's own address, and how far into it Spotify is. */
    val song: String,
    val atMs: Long,
    /** What play was pressed on: an album or a playlist, or nothing for a list an app gave it. */
    val from: String,
    /** Where Spotify keeps the album the song is on. */
    val albumUri: String,
    /** What Spotify would refuse at the moment, in its own words. */
    val cannot: Set<String>,
    val lengthMs: Long = 0,
    val shuffled: Boolean = false,
    /** "off", "context" for the album or playlist over again, or "track". */
    val repeat: String = "off",
    /** Who sings the song, which a phone and a room tell of instead of the album's own act. */
    val singer: String = ""
) {

    /** The song is not by the act the album is filed under, as on one that is by "Various Artists". */
    val isOfMany: Boolean get() = singer.isNotEmpty() && !Normalize.namesOverlap(artist, singer)

    fun isBy(act: String): Boolean =
        Normalize.namesOverlap(artist, act) || Normalize.namesOverlap(singer, act)

    companion object {
        /** Null for anything that is not a song: an advertisement, a podcast, or nothing at all. */
        fun of(json: JSONObject?): OnDevice? {
            val device = Device.of(json?.optJSONObject("device")) ?: return null
            val item = json?.optJSONObject("item")?.takeIf { it.str("type", "track") == "track" } ?: return null
            val album = item.optJSONObject("album") ?: JSONObject()
            return OnDevice(
                device, album.str("name"),
                // The album's own act: a guest on one song did not make the record.
                actsOf(album).ifEmpty { actsOf(item) }, item.str("name"),
                playing = json.bool("is_playing"),
                artUrl = objects(album.optJSONArray("images")).firstOrNull()?.str("url").orEmpty(),
                song = item.str("uri"), atMs = json.optLong("progress_ms"),
                from = json.optJSONObject("context")?.str("uri").orEmpty(),
                albumUri = album.str("uri"), cannot = refused(json), lengthMs = item.optLong("duration_ms"),
                shuffled = json.bool("shuffle_state") || json.bool("smart_shuffle"),
                repeat = json.str("repeat_state", "off"), singer = actsOf(item)
            )
        }

        private fun refused(json: JSONObject): Set<String> {
            val said = json.optJSONObject("actions")?.optJSONObject("disallows") ?: return emptySet()
            return said.keys().asSequence().filter { said.bool(it) }.toSet()
        }
    }
}

/** The acts of an album or a song. Parted by a slash, as Roon does, which is where a lookup finds the first of them. */
internal fun actsOf(json: JSONObject): String =
    objects(json.optJSONArray("artists")).map { it.str("name") }.filter(String::isNotEmpty).joinToString(" / ")

/** A song that is still to come. */
internal data class Upcoming(
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val artUrl: String,
    val lengthMs: Long,
    /** The address it has where it cannot be played and this one is played for it, or empty. */
    val linkedFrom: String = ""
) {

    companion object {
        /** An episode of a podcast has a show where a song has its act and its album. */
        fun of(json: JSONObject): Upcoming? {
            val uri = json.str("uri").ifEmpty { return null }
            val album = json.optJSONObject("album") ?: json.optJSONObject("show") ?: JSONObject()
            val art = objects(album.optJSONArray("images")).map { it.str("url") }
            return Upcoming(
                uri, json.str("name"), actsOf(json).ifEmpty { album.str("name") }, album.str("name"),
                // The smallest: it is drawn the size of a stamp.
                artUrl = art.lastOrNull().orEmpty(), lengthMs = json.optLong("duration_ms"),
                linkedFrom = json.optJSONObject("linked_from")?.str("uri").orEmpty()
            )
        }
    }
}

/** The [songs] that are to come [after] the one at that address. */
internal class Told(val after: String, val songs: List<Upcoming>)

/** Spotify at one moment. [device] is null when none is active, and [on] when no song is on it. */
internal class Moment(val device: Device?, val on: OnDevice?)

/** What the person's Spotify is open on and what it plays. Only read. */
internal class SpotifyPlayer(private val api: SpotifyApi, private val clock: () -> Long = System::currentTimeMillis) {

    private class Heard(val at: Long, val commands: Int, val moment: Moment)

    @Volatile private var last: Heard? = null

    /** What the music was on when that was last asked. */
    val device: Device? get() = last?.moment?.device

    /** How loud that is, by Spotify's word or by what it was last told. */
    @Volatile var volume: Int? = null

    private val commands = AtomicInteger()

    /** What was heard before a command may no longer be so. */
    fun commanded() {
        commands.incrementAndGet()
    }

    fun ask(): Moment {
        val before = commands.get()
        val moment = api.get(PLAYER).let { Moment(Device.of(it?.optJSONObject("device")), OnDevice.of(it)) }
        last = Heard(clock(), before, moment)
        volume = moment.device?.volume
        return moment
    }

    fun now(): OnDevice? = ask().on

    /** What Spotify has said a moment ago, with the song as far as it is by now, or null. */
    fun known(): Moment? {
        val heard = last?.takeIf { it.commands == commands.get() } ?: return null
        val ago = clock() - heard.at
        if (ago !in 0 until SAME_MOMENT_MS) return null
        val on = heard.moment.on?.let { if (it.playing) it.copy(atMs = minOf(it.atMs + ago, it.lengthMs)) else it }
        return Moment(heard.moment.device, on)
    }

    /** One answer is about every room, and they are all asked about at the same moment. */
    @Synchronized
    fun recent(): Moment = known() ?: ask()

    /** What follows, as far as Spotify tells: about twenty songs, in the order they will be played. */
    fun queue(): Told = api.get("$PLAYER/queue").let { said ->
        Told(
            said?.optJSONObject("currently_playing")?.str("uri").orEmpty(),
            objects(said?.optJSONArray("queue")).mapNotNull(Upcoming::of)
        )
    }

    /**
     * Spotify leaves some models out of its list, but names the one that is playing whatever it
     * is. So that is asked too, when none of those listed is the one.
     */
    fun devices(): List<Device> {
        val listed = objects(api.get("$PLAYER/devices")?.optJSONArray("devices")).mapNotNull(Device::of)
        val other = if (listed.any { it.active }) null else ask().device
        return listOfNotNull(other) + listed
    }

    companion object {
        const val PLAYER = "/me/player"

        /** The rooms, the bar and the buttons all want to know at once. */
        private const val SAME_MOMENT_MS = 2_000L
    }
}
