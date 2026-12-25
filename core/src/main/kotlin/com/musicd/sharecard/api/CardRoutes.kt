package com.musicd.sharecard.api

import com.musicd.sharecard.Log
import com.musicd.sharecard.api.Json.putOrNull
import com.musicd.sharecard.device.Hearing
import com.musicd.sharecard.device.PhoneMusic
import com.musicd.sharecard.discover.PlayHistory
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.settings.SettingsStore
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.Room
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.source.ZoneRef
import com.musicd.sharecard.source.heardIn
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * A room, naming its source: with Roon in the house one room can be listed twice,
 * and the two entries answer differently.
 */
internal fun zoneJson(zone: ZoneRef): JSONObject = JSONObject()
    .put("uid", zone.id)
    .put("name", zone.name)
    .put("room", zone.name)
    .put("source", zone.source)
    .put("rooms", Json.strings(zone.rooms))

/** The rooms, and the card or the chooser drawn from what they are playing. */
internal class CardRoutes(
    private val sources: Sources,
    private val settingsStore: SettingsStore,
    private val queue: QueueRoutes,
    private val history: PlayHistory,
    private val access: Access,
    private val music: PhoneMusic
) {

    /** Where the history is written, so that no card ever waits on a file. */
    private val remembering = Executors.newSingleThreadExecutor { r ->
        Thread(r, "sharecard-history").apply { isDaemon = true }
    }

    /**
     * The rooms known now. `searching` says that there may be more of them, which `found=1`
     * waits for. `refresh=1` searches again first.
     */
    fun zones(request: Request): Response {
        val pressed = request.param("refresh") == "1"
        if (pressed) sources.search.begin()
        if (pressed || request.param("found") == "1") sources.search.finish()
        val searching = sources.search.isGoing
        return Json.obj(
            JSONObject()
                .put("zones", Json.array(sources.zones().map(::zoneJson)))
                .put("searching", searching)
                .putOrNull("selected", sources.preferredZoneId)
        )
    }

    /**
     * What the card is about.
     *
     * `zone=` asks about one room and is answered about that room, silence
     * included. Without it the question is what is on in the house: the phone in
     * the asker's hand first, then a chooser if several rooms are playing, then
     * the best single answer.
     *
     * An answer is what is known now, and says with `settled` whether it is the last word. If
     * it is not, the same question is asked again, and with `found=1` waits for the search.
     */
    fun nowPlaying(request: Request): Response {
        val onDevice = access.isLoopback(request.remoteAddress)
        if (request.param("here") == "1") return hereFirst(onDevice)

        // Only a room somebody named is remembered. Pinning whichever room
        // answered would stop "whatever's playing" from following the house.
        val wanted = request.param("zone")?.takeIf { it.isNotBlank() }
        sources.preferredZoneId = wanted
        if (request.param("refresh") == "1") sources.search.begin()
        if (request.param("found") == "1") sources.search.finish()

        // Asked first: a room that is found while the others answer is not in the answer.
        val searching = sources.search.isGoing
        if (wanted == null) return anywhere(onDevice, searching)
        val known = !searching || sources.zones().any { it.id == wanted }
        return answer(sources.inZone(wanted), onDevice, wanted, known)
    }

    /**
     * Waits until the music on this phone has moved on since the page was told `have`, and then
     * the page asks what is playing. Only the phone's own page can follow it.
     */
    fun changes(request: Request): Response {
        val count = if (access.isLoopback(request.remoteAddress)) {
            music.after(request.param("have")?.toIntOrNull(), FOLLOW_MS)
        } else {
            Hearing.Count(0, follows = false)
        }
        return Json.obj(JSONObject().put("have", count.have).put("follows", count.follows))
    }

    private fun anywhere(onDevice: Boolean, searching: Boolean): Response {
        if (onDevice) sources.here()?.let { return card(it, onDevice, null) }
        val rooms = sources.rooms()
        if (onDevice) sources.elsewhere()?.heardIn(rooms)?.let { return card(it, onDevice, null) }
        if (rooms.count { it.playing?.state?.isPlaying == true } > 1) {
            return Json.obj(chooserJson(rooms, onDevice))
        }
        return answer(sources.nowPlaying(null), onDevice, null, !searching)
    }

    /** Music that plays is the last word. A paused record or none is only when it is [settled]. */
    private fun answer(playing: Playing?, onDevice: Boolean, wanted: String?, settled: Boolean): Response {
        val sure = settled || playing?.state?.isPlaying == true
        if (playing == null || playing.isEmpty) return nothing(onDevice, wanted, sure)
        return card(playing, onDevice, wanted, sure)
    }

    /**
     * Is it this phone? The page asks this before it lists rooms, because what the phone knows
     * must not wait for the network. It leaves the remembered room alone, and stands aside when
     * that is a different one.
     *
     * For music that this phone is steering somewhere else the record is known, and the room is
     * for the next answer to name.
     */
    private fun hereFirst(onDevice: Boolean): Response {
        val chosen = sources.preferredZoneId
        val playing = if (onDevice) sources.here() else null
        if (playing != null && (chosen == null || chosen == playing.zoneId)) {
            return card(playing, onDevice, chosen)
        }
        val steered = if (onDevice && chosen == null) sources.elsewhere() else null
        if (steered != null) {
            return card(steered.copy(source = "", zoneName = ""), onDevice, null, settled = false)
        }
        return Json.obj(
            JSONObject().put("playing", false).put("settled", false).put("grant", grant(onDevice, chosen))
        )
    }

    /**
     * Whether to offer the button that opens Android's permission screen. Only on
     * the device itself, which is the only place it can be granted.
     */
    private fun grant(onDevice: Boolean, zoneId: String?): Boolean =
        onDevice && sources.needsAccess(zoneId)

    private fun card(playing: Playing, onDevice: Boolean, wanted: String?, settled: Boolean = true): Response =
        Json.obj(about(playing, onDevice, wanted, settled))

    /** What a card is drawn from. */
    fun about(playing: Playing, onDevice: Boolean, wanted: String?, settled: Boolean = true): JSONObject {
        val answer = cardJson(playing, onDevice)
            .put("settled", settled)
            .put("notices", Json.strings(sources.notices(onDevice)))
            .put("grant", grant(onDevice, wanted))
        remember(playing.artist, playing.album)
        return answer
    }

    /** Throwable at both levels, because no failure here may cost a card. */
    private fun remember(artist: String, album: String) {
        if (artist.isBlank()) return
        try {
            remembering.execute {
                try {
                    history.remember(artist, album)
                } catch (t: Throwable) {
                    Log.w(API_TAG, "could not remember $artist: $t")
                }
            }
        } catch (t: Throwable) {
            Log.w(API_TAG, "could not queue the history write: $t")
        }
    }

    private fun nothing(onDevice: Boolean, wanted: String?, settled: Boolean): Response = Json.obj(
        JSONObject()
            .put("playing", false)
            .put("settled", settled)
            .put("reason", reasonForNothing(wanted, onDevice))
            .put("grant", grant(onDevice, wanted))
            .put("notices", Json.strings(sources.notices(onDevice)))
    )

    /**
     * Why there is no card. It has to name the right cause: "no players found"
     * sends people to look at their network when the fix may be a switch in
     * Settings or a permission.
     */
    private fun reasonForNothing(zoneId: String?, onDevice: Boolean): String = when {
        settingsStore.read().noZonesChosen && sources.allZones().isNotEmpty() ->
            "No rooms are switched on yet. Open Settings \u2192 Zones and choose which to show."
        settingsStore.read().noZonesChosen ->
            "No players found yet. They appear in Settings \u2192 Zones as they answer."
        !sources.anyZones() -> "No players found on the network."
        grant(onDevice, zoneId) -> "Android is not letting this app see what your phone is playing."
        zoneId == null -> "Nothing is playing."
        else -> {
            val name = sources.zones().firstOrNull { it.id == zoneId }?.name
            if (name != null) "Nothing is playing in $name." else "Nothing is playing there."
        }
    }

    /**
     * Every room and what it is playing. Silent rooms are listed too, or they
     * would look as if they had dropped off the network. The page draws the grid
     * on `choose` and never counts the rooms itself.
     */
    private fun chooserJson(rooms: List<Room>, onDevice: Boolean): JSONObject = JSONObject()
        .put("choose", true)
        .put("settled", true)
        .put("playing", false)
        .put(
            "rooms",
            Json.array(
                rooms.map { room ->
                    val playing = room.playing
                    JSONObject()
                        .put("uid", room.zone.id)
                        .put("name", room.zone.name)
                        .put("source", room.zone.source)
                        .put("playing", playing?.state?.isPlaying == true)
                        .putOrNull("album", playing?.album.orEmpty())
                        .putOrNull("artist", playing?.artist.orEmpty())
                        .putOrNull("track", playing?.track.orEmpty())
                        .putOrNull("art", playing?.let(::artPath))
                }
            )
        )
        .put("notices", Json.strings(sources.notices(onDevice)))
        .put("grant", grant(onDevice, null))

    private fun cardJson(playing: Playing, onDevice: Boolean): JSONObject = JSONObject()
        .put("playing", playing.state.isPlaying)
        .put("state", playing.state.name)
        .put("stream", playing.isStream)
        .put("source", playing.source)
        .put(
            "zone",
            JSONObject()
                .put("uid", playing.zoneId)
                .put("name", playing.zoneName)
                .put("room", playing.zoneName)
                .put("source", playing.source)
                .put("canQueue", queue.canQueue(playing))
                .put("canPlay", queue.canPlay(playing, onDevice))
        )
        .putOrNull("album", playing.album)
        .putOrNull("artist", playing.artist)
        .putOrNull("track", playing.track)
        .putOrNull("art", artPath(playing))
        .putOrNull("service", playing.service)

    /** Where the page asks for the cover, or null when the source has none. */
    private fun artPath(playing: Playing): String? =
        playing.artUrl.takeIf { it.isNotEmpty() }?.let(::artLink)

    private companion object {
        /** Long, because the page asks again after it, and may do so all day behind other apps. */
        const val FOLLOW_MS = 300_000L
    }
}
