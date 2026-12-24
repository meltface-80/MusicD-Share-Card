package com.musicd.sharecard.spotify

import com.musicd.sharecard.bool
import com.musicd.sharecard.str
import org.json.JSONObject

/** Something that Spotify is open on: a phone, a speaker, a music player of its own. */
internal data class Device(
    val name: String,
    val kind: String,
    val active: Boolean,
    /** What a command is sent to. Spotify changes it, so it is never kept. */
    val id: String = "",
    /** Spotify passes no app's commands on to it. */
    val restricted: Boolean = false
) {

    companion object {
        /** Null without a name, which is all that anybody could know it by. */
        fun of(json: JSONObject?): Device? {
            val name = json?.str("name").orEmpty().trim().replace(SPACES, " ").ifEmpty { return null }
            return Device(
                name, json?.str("type").orEmpty(), active = json?.bool("is_active") == true,
                id = json?.str("id").orEmpty(), restricted = json?.bool("is_restricted") == true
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
    val cannot: Set<String>
) {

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
                albumUri = album.str("uri"), cannot = refused(json)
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

/** Spotify at one moment. [device] is null when none is active, and [on] when no song is on it. */
internal class Moment(val device: Device?, val on: OnDevice?)

/** What the person's Spotify is open on and what it plays. Only read. */
internal class SpotifyPlayer(private val api: SpotifyApi) {

    fun ask(): Moment = api.get(PLAYER).let { Moment(Device.of(it?.optJSONObject("device")), OnDevice.of(it)) }

    fun now(): OnDevice? = ask().on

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
    }
}
