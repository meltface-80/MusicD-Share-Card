package com.musicd.sharecard.spotify

import com.musicd.sharecard.bool
import com.musicd.sharecard.str
import org.json.JSONObject

/** Something that Spotify is open on: a phone, a speaker, a music player of its own. */
internal data class Device(val name: String, val kind: String, val active: Boolean) {

    companion object {
        /** Null without a name, which is all that anybody could know it by. */
        fun of(json: JSONObject?): Device? {
            val name = json?.str("name").orEmpty().trim().replace(SPACES, " ").ifEmpty { return null }
            return Device(name, json?.str("type").orEmpty(), json?.bool("is_active") == true)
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
    val artUrl: String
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
                acts(album).ifEmpty { acts(item) }, item.str("name"),
                playing = json.bool("is_playing"),
                artUrl = objects(album.optJSONArray("images")).firstOrNull()?.str("url").orEmpty()
            )
        }

        /** Parted by a slash, as Roon does, which is where a lookup finds the first of them. */
        private fun acts(json: JSONObject) =
            objects(json.optJSONArray("artists")).map { it.str("name") }.filter(String::isNotEmpty).joinToString(" / ")
    }
}

/** What the person's Spotify is open on and what it plays. Only read. */
internal class SpotifyPlayer(private val api: SpotifyApi) {

    fun now(): OnDevice? = OnDevice.of(api.get(PLAYER))

    /**
     * Spotify leaves some models out of its list, but names the one that is playing whatever it
     * is. So that is asked too, when none of those listed is the one.
     */
    fun devices(): List<Device> {
        val listed = objects(api.get("$PLAYER/devices")?.optJSONArray("devices")).mapNotNull(Device::of)
        val other = if (listed.any { it.active }) null else Device.of(api.get(PLAYER)?.optJSONObject("device"))
        return (listOfNotNull(other) + listed).distinctBy { it.name }
    }

    private companion object {
        const val PLAYER = "/me/player"
    }
}
