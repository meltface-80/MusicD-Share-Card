package com.musicd.sharecard

import com.musicd.sharecard.device.DeviceAudio
import com.musicd.sharecard.device.DeviceAudio.Access
import com.musicd.sharecard.device.DeviceAudio.Report
import com.musicd.sharecard.device.DeviceAudio.Session
import com.musicd.sharecard.device.DeviceSource
import com.musicd.sharecard.device.VolumeWatch
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.settings.Settings
import com.musicd.sharecard.settings.SettingsStore
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.spotify.SpotifyStore
import org.json.JSONObject

/** The api of a phone whose Spotify plays the second song of Goo on a music player across the room. */
internal class PlayingOnR7(
    val store: SpotifyStore = FakeSpotify.signedIn(), private val volume: VolumeWatch = VolumeWatch.NONE
) {

    val spotify = FakeSpotify().apply {
        albums["goo"] = Triple("Goo", "Sonic Youth", 5)
        albums["dirty"] = Triple("Dirty", "Sonic Youth", 3)
        devices = listOf(R7, "Kitchen")
    }

    init {
        play(2)
    }

    /** Song [number] of Goo is on the FiiO. */
    fun play(number: Int) {
        spotify.plays("goo", number)
        spotify.on(R7)
    }

    /** The music app this phone has open, and the rooms. */
    var app = "com.spotify.music"
    val sources = Sources(listOf(DeviceSource(DeviceAudio {
        Report(Access.GRANTED, listOf(
            Session(app, "Player", "PAUSED", title = "Goo 2", artist = "Sonic Youth", album = "Goo")
        ))
    }, { true })))

    fun api(store: SpotifyStore = this.store) = cardApi(
        sources, SettingsStore.inMemory(Settings(enabledZones = setOf(DeviceSource.ZONE_ID))),
        pin = { PIN }, spotify = spotify.account(store, volume = volume)
    )

    val api = api()

    /** Somebody looks again, some time after the last thing that happened. */
    fun buttons(
        album: String = "Goo", service: String = "spotify", from: String = ON_DEVICE,
        more: Map<String, String> = emptyMap()
    ): JSONObject {
        spotify.now += LATER_MS
        val asked = mapOf("album" to album, "artist" to "Sonic Youth", "service" to service) + more
        return api.get("/api/spotify/player", asked, from).json
    }

    fun send(path: String, vararg said: Pair<String, String>): Response {
        val body = JSONObject().put("album", "Goo").put("artist", "Sonic Youth")
        for ((key, value) in said) body.put(key, value)
        return api.post("/api/spotify/$path", body.toString(), ON_DEVICE)
    }

    fun commands() = spotify.asked.filter { !it.startsWith("GET ") && "/api/token" !in it }

    companion object {
        const val PIN = "482913"
        const val LATER_MS = 3_000L
        const val R7 = "FiiO R7"
    }
}
