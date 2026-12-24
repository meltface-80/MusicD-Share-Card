package com.musicd.sharecard.api

import com.musicd.sharecard.Log
import com.musicd.sharecard.api.Json.putOrNull
import com.musicd.sharecard.api.LibraryRoutes.Companion.connected
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.meta.StreamingLinks
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.source.plainlyNamed
import com.musicd.sharecard.spotify.Device
import com.musicd.sharecard.spotify.OnDevice
import com.musicd.sharecard.spotify.Spotify
import com.musicd.sharecard.spotify.SpotifyRefused
import com.musicd.sharecard.spotify.SpotifyRemote
import com.musicd.sharecard.spotify.SpotifyRemote.Dial
import com.musicd.sharecard.spotify.SpotifyRemote.Outcome
import com.musicd.sharecard.spotify.SpotifyRemote.Press
import com.musicd.sharecard.spotify.SpotifySource.Companion.asPlaying
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONObject

/** Spotify's buttons under the card: play, pause, skip, which device, and a record to play now. */
internal class PlayerRoutes(
    private val spotify: Spotify?,
    private val sources: Sources,
    private val cards: CardRoutes,
    private val access: Access
) {

    /** The record a question or a command is about: the one on the card, or the one to play. */
    private class Named(val album: String, val artist: String)

    /**
     * The buttons for the record that is shown, and how far its song is, or `shown: false` where
     * they would act on something else: on another record, or for somebody who may not press them.
     * `heard` is the song this phone has just told of, and `playing` whether it said that it plays.
     *
     * With nothing active there is still something to resume, if the record came from Spotify.
     */
    fun read(request: Request): Response {
        val remote = spotify?.takeIf { it.connected && access.mayConfigure(request) }?.remote ?: return hidden()
        val now = try {
            remote.look(request.param("heard").orEmpty(), request.param("playing")?.let { it == "1" })
        } catch (e: SpotifyRefused) {
            Log.i(API_TAG, "no buttons for Spotify: ${e.why}")
            return hidden()
        }
        val card = Named(request.param("album").orEmpty(), request.param("artist").orEmpty())
        val isIts = if (now.device == null) request.param("service") == StreamingLinks.SPOTIFY else isOn(now.on, card)
        if (!isIts) return hidden()
        val uri = now.on?.albumUri.orEmpty()
        return Json.obj(
            buttons(now.device, now.on).put("uri", uri)
                .put("saved", (if (uri.isEmpty()) null else spotify.library.has(uri)) ?: JSONObject.NULL)
        )
    }

    private fun hidden(): Response = Json.obj(JSONObject().put("shown", false))

    /** The songs that are still to come, and the records that wait behind them. */
    fun queue(request: Request): Response = access.guard(request) {
        connected(spotify) { spotify ->
            val next = spotify.player.next().map { song ->
                JSONObject().put("uri", song.uri).put("title", song.title).put("artist", song.artist)
                    .put("album", song.album).put("lengthMs", song.lengthMs)
                    .putOrNull("art", song.artUrl.takeIf { it.isNotEmpty() }?.let(::artLink))
            }
            val waiting = spotify.state.waiting.map { JSONObject().put("album", it.album).put("artist", it.artist) }
            Json.obj(JSONObject().put("next", Json.array(next)).put("waiting", Json.array(waiting)))
        }
    }

    /** What the music can be sent to. Somebody's own devices, so not for the whole house. */
    fun devices(request: Request): Response = access.guard(request) {
        connected(spotify) { Json.obj(JSONObject().put("devices", listed(it.remote.devices()))) }
    }

    fun press(request: Request): Response = with(request) { spotify, body ->
        val what = body.str("do")
        val dial = Dial.of(what)?.takeIf { it.takes(body.str("to")) }
        val press = Press.of(what)
        val outcome = when {
            dial != null -> spotify.remote.set(dial, body.str("to"))
            press != null -> spotify.remote.press(press, body.strOrNull("device"))
            else -> return@with Json.error(400, "There is no such button.")
        }
        answer(request, outcome, named(body))
    }

    fun move(request: Request): Response = with(request) { spotify, body ->
        val id = body.strOrNull("device") ?: return@with Json.error(400, "No device named.")
        answer(request, spotify.remote.moveTo(id).also(::follow), named(body))
    }

    fun start(request: Request): Response = with(request) { spotify, body ->
        val record = named(body)
        if (record.album.isEmpty()) return@with Json.error(400, "No album named.")
        val uri = LibraryRoutes.addressIn(body) ?: spotify.addressOf(record.album, record.artist)
        val outcome = spotify.remote.start(uri, body.strOrNull("device"))
        answer(request, outcome.also(::follow), record)
    }

    /** The remembered room goes where the music went, or the next card would be about the one it left. */
    private fun follow(outcome: Outcome) {
        val chosen = sources.preferredZoneId ?: return
        val name = (outcome as? Outcome.Done)?.device?.name ?: return
        val there = sources.zones().filter { it.name == name }.map { it.id }
        if (chosen !in there) sources.preferredZoneId = there.firstOrNull()
    }

    private fun named(body: JSONObject) = Named(body.str("album").trim(), body.str("artist").trim())

    private fun with(request: Request, act: (Spotify, JSONObject) -> Response): Response =
        connected(spotify) { act(it, Json.body(request)) }

    private fun answer(request: Request, outcome: Outcome, card: Named): Response = Json.obj(
        when (outcome) {
            is Outcome.Where -> JSONObject().put("choose", listed(outcome.devices))
            is Outcome.Done -> buttons(outcome.device, outcome.on)
                .put("said", "Playing on ${outcome.device.name}")
                .putOrNull("selected", sources.preferredZoneId)
                .putCard(request, outcome, card)
        }
    )

    /**
     * `changed` says that the card is about a record that is no longer on, and `card` is the one
     * that is. It is Spotify's word: the phone and the rooms may still be on the last one.
     */
    private fun JSONObject.putCard(request: Request, done: Outcome.Done, card: Named): JSONObject {
        val changed = done.another || done.on != null && !isOn(done.on, card)
        val now = done.on?.takeIf { changed }?.asPlaying()?.plainlyNamed()
            ?.let { cards.about(it, access.isLoopback(request.remoteAddress), it.zoneId) }
        return put("changed", changed).put("card", now ?: JSONObject.NULL)
    }

    private fun isOn(on: OnDevice?, card: Named): Boolean = on != null &&
        Normalize.namesOverlap(on.album, card.album) && Normalize.namesOverlap(on.artist, card.artist)

    /** What is drawn, and which of it can be pressed. */
    private fun buttons(device: Device?, on: OnDevice?): JSONObject {
        val middle = if (on?.playing == true) Press.PAUSE else Press.PLAY
        val drawn = when {
            device == null -> listOf(Press.PLAY)
            device.restricted -> emptyList()
            else -> listOf(Press.PREVIOUS, middle, Press.NEXT)
        }
        return JSONObject()
            .put("shown", true)
            .put("playing", on?.playing == true)
            .put("device", device?.name.orEmpty())
            .put("track", on?.track.orEmpty())
            .put("atMs", on?.atMs ?: 0)
            .put("lengthMs", on?.lengthMs ?: 0)
            .put("shuffle", on?.shuffled == true)
            .put("repeat", on?.repeat ?: "off")
            .put("volume", device?.volume ?: JSONObject.NULL)
            .put("sets", Json.strings(DIALS.filter { (dial, _) -> canSet(dial, device, on) }.map { it.key.wire }))
            .put("buttons", Json.array(drawn.map { press ->
                JSONObject().put("do", press.wire).put("can", REFUSALS[press] !in on?.cannot.orEmpty())
            }))
            .putOrNull("why", device?.takeIf { it.restricted }?.let(SpotifyRemote::notLetInto))
    }

    private fun canSet(dial: Dial, device: Device?, on: OnDevice?): Boolean = when {
        on == null || device == null || device.restricted -> false
        dial == Dial.VOLUME -> device.volume != null
        else -> DIALS.getValue(dial).none(on.cannot::contains)
    }

    private fun listed(devices: List<Device>) = Json.array(devices.map {
        JSONObject().put("id", it.id).put("name", it.name).put("active", it.active)
    })

    private companion object {
        /** What Spotify calls the skips that it would refuse. */
        val REFUSALS = mapOf(Press.PREVIOUS to "skipping_prev", Press.NEXT to "skipping_next")

        /** And the settings. */
        val DIALS = mapOf(
            Dial.SEEK to listOf("seeking"), Dial.VOLUME to emptyList(), Dial.SHUFFLE to listOf("toggling_shuffle"),
            Dial.REPEAT to listOf("toggling_repeat_context", "toggling_repeat_track")
        )
    }
}
