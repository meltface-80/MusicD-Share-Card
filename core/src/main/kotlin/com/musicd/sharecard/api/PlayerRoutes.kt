package com.musicd.sharecard.api

import com.musicd.sharecard.Log
import com.musicd.sharecard.api.Json.putOrNull
import com.musicd.sharecard.api.LibraryRoutes.Companion.connected
import com.musicd.sharecard.device.Hearing
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.meta.StreamingLinks
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.source.plainlyNamed
import com.musicd.sharecard.spotify.Device
import com.musicd.sharecard.spotify.Moment
import com.musicd.sharecard.spotify.OnDevice
import com.musicd.sharecard.spotify.Spotify
import com.musicd.sharecard.spotify.SpotifyRefused
import com.musicd.sharecard.spotify.SpotifyRemote
import com.musicd.sharecard.spotify.SpotifyRemote.Dial
import com.musicd.sharecard.spotify.SpotifyRemote.Outcome
import com.musicd.sharecard.spotify.SpotifyRemote.Press
import com.musicd.sharecard.spotify.SpotifySource.Companion.asPlaying
import com.musicd.sharecard.spotify.isSameSong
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
     *
     * `itself` says that nobody has pressed anything. Then the answer may be that it was not looked,
     * and where Spotify went on to another record that one comes with it, or a new round would begin.
     */
    fun read(request: Request): Response {
        val account = spotify?.takeIf { it.connected && access.mayConfigure(request) } ?: return hidden()
        val isItself = request.param("itself") == "1"
        val wait = if (isItself && account.player.known() == null) account.ownLooks.begin() else 0
        if (wait > 0) return unseen(wait)
        val now = try {
            account.remote.look(request.param("heard").orEmpty(), request.param("playing")?.let { it == "1" })
        } catch (e: SpotifyRefused) {
            Log.i(API_TAG, "Spotify did not say what it plays: ${e.why}")
            return unseen(account.ownLooks.nextAfterNothing())
        }
        val isIts = if (now.device == null) isSpotifys(request) else isOn(now.on, named(request))
        if (!isIts) otherSong(request, account, now)?.let { return it }
        val uri = now.on?.albumUri.orEmpty()
        val answer = buttons(now.device, now.on).put("uri", uri)
        // The page knows whether that one is saved.
        if (!isItself || uri != request.param("uri")) answer.putSaved(account, uri)
        return Json.obj(answer)
    }

    /**
     * Waits until somebody has turned the music up or down since the page was told `have`, with the
     * keys of this phone too. Only the phone's own page can follow it. `volume` is null where the
     * phone does not know.
     */
    fun volume(request: Request): Response {
        val loudness = spotify?.takeIf { it.connected && access.isLoopback(request.remoteAddress) }?.loudness
        val count = loudness?.after(request.param("have")?.toIntOrNull(), TURNED_MS)
            ?: Hearing.Count(0, follows = false)
        return Json.obj(
            JSONObject().put("have", count.have).put("follows", count.follows)
                .put("volume", loudness?.takeIf { count.follows }?.now() ?: JSONObject.NULL)
        )
    }

    private fun hidden(): Response = Json.obj(JSONObject().put("shown", false))

    /** Everything stays as it is, and the page may look again after [nextMs]. */
    private fun unseen(nextMs: Long?): Response =
        Json.obj(JSONObject().put("looked", false).put("nextMs", nextMs ?: JSONObject.NULL))

    /**
     * What to say when the names do not agree, or null where the buttons are the card's all the same:
     * on one record by many acts each song has another name, and Spotify may still have the last one.
     */
    private fun otherSong(request: Request, account: Spotify, now: Moment): Response? {
        val card = named(request)
        val heard = request.param("heard").orEmpty()
        val isItself = request.param("itself") == "1"
        val isOnIt = isSpotifys(request) && now.on?.isOfMany == true && isSameName(now.on.album, card.album)
        return when {
            isOnIt && heard.isNotEmpty() ->
                if (isSameSong(heard, now.on?.track.orEmpty())) null else unseen(account.ownLooks.nextAfterNothing())
            isOnIt && !isItself -> null
            isItself -> instead(request, account, now)
            else -> hidden().also {
                val on = now.on?.let { "${it.artist} / ${it.album}, sung by ${it.singer}" } ?: "no song"
                Log.i(API_TAG, "no buttons: Spotify plays $on, and the card is ${card.artist} / ${card.album}")
            }
        }
    }

    private fun isSpotifys(request: Request) = request.param("service") == StreamingLinks.SPOTIFY

    private fun isSameName(told: String, shown: String): Boolean =
        Normalize.text(Normalize.albumName(told)) == Normalize.text(Normalize.albumName(shown))

    /**
     * The record that Spotify went on to, where the page was about Spotify's last one. Not what this
     * phone plays itself, and nothing about a room that somebody chose and Spotify does not play in.
     */
    private fun instead(request: Request, account: Spotify, now: Moment): Response {
        val on = now.on?.takeIf { it.album.isNotEmpty() && request.param("heard").isNullOrEmpty() } ?: return hidden()
        val playing = on.namedLike(named(request))
        val room = request.param("zone").orEmpty()
        if (room.isNotEmpty() && room != playing.zoneId) return hidden()
        return Json.obj(
            buttons(now.device, on).put("uri", on.albumUri).putSaved(account, on.albumUri)
                .put("card", cards.about(playing, access.isLoopback(request.remoteAddress), playing.zoneId))
        )
    }

    private fun JSONObject.putSaved(account: Spotify, uri: String): JSONObject =
        put("saved", (if (uri.isEmpty()) null else account.library.has(uri)) ?: JSONObject.NULL)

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
        answer(request, outcome, body)
    }

    fun move(request: Request): Response = with(request) { spotify, body ->
        val id = body.strOrNull("device") ?: return@with Json.error(400, "No device named.")
        answer(request, spotify.remote.moveTo(id).also(::follow), body)
    }

    /** `at` is the place of the song to begin with, in the album or playlist. */
    fun start(request: Request): Response = with(request) { spotify, body ->
        val record = named(body)
        if (record.album.isEmpty()) return@with Json.error(400, "No album named.")
        val uri = LibraryRoutes.addressIn(body) ?: spotify.addressOf(record.album, record.artist)
        val outcome = spotify.remote.start(uri, body.strOrNull("device"), maxOf(0, body.optInt("at")))
        answer(request, outcome.also(::follow), record)
    }

    /** The remembered room goes where the music went, or the next card would be about the one it left. */
    private fun follow(outcome: Outcome) {
        val chosen = sources.preferredZoneId ?: return
        val name = (outcome as? Outcome.Done)?.device?.name ?: return
        val there = sources.zones().filter { it.name == name }.map { it.id }
        if (chosen !in there) sources.preferredZoneId = there.firstOrNull()
    }

    private fun named(request: Request) =
        Named(request.param("album").orEmpty(), request.param("artist").orEmpty())

    private fun named(body: JSONObject) = Named(body.str("album").trim(), body.str("artist").trim())

    private fun with(request: Request, act: (Spotify, JSONObject) -> Response): Response =
        connected(spotify) { act(it, Json.body(request)) }

    /** What there is to press now, for whoever looks at the card that [body] names. */
    fun answer(request: Request, outcome: Outcome, body: JSONObject): Response = answer(request, outcome, named(body))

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
        val now = done.on?.takeIf { changed }?.namedLike(card)
            ?.let { cards.about(it, access.isLoopback(request.remoteAddress), it.zoneId) }
        return put("changed", changed).put("card", now ?: JSONObject.NULL)
    }

    /** The next card. On the same record it names who sings the song, if the last [card] did. */
    private fun OnDevice.namedLike(card: Named): Playing {
        val isSung = isSameName(album, card.album) && !Normalize.namesOverlap(artist, card.artist)
        val playing = asPlaying()
        return (if (isSung && singer.isNotEmpty()) playing.copy(artist = singer) else playing).plainlyNamed()
    }

    private fun isOn(on: OnDevice?, card: Named): Boolean =
        on != null && Normalize.namesOverlap(on.album, card.album) && on.isBy(card.artist)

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
            .put("song", on?.song.orEmpty())
            .put("atMs", on?.atMs ?: 0)
            .put("lengthMs", on?.lengthMs ?: 0)
            // When to look again without being asked to.
            .put("nextMs", spotify?.ownLooks?.nextMs(on) ?: JSONObject.NULL)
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
        /** Not for long: the page goes away without a word when the slider is closed. */
        const val TURNED_MS = 20_000L

        /** What Spotify calls the skips that it would refuse. */
        val REFUSALS = mapOf(Press.PREVIOUS to "skipping_prev", Press.NEXT to "skipping_next")

        /** And the settings. */
        val DIALS = mapOf(
            Dial.SEEK to listOf("seeking"), Dial.VOLUME to emptyList(), Dial.SHUFFLE to listOf("toggling_shuffle"),
            Dial.REPEAT to listOf("toggling_repeat_context", "toggling_repeat_track")
        )
    }
}
