package com.musicd.sharecard.api

import com.musicd.sharecard.Log
import com.musicd.sharecard.api.Json.putOrNull
import com.musicd.sharecard.discover.PlayHistory
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.settings.SettingsStore
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.Room
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.source.ZoneRef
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
    private val access: Access
) {

    /** Where the history is written, so that no card ever waits on a file. */
    private val remembering = Executors.newSingleThreadExecutor { r ->
        Thread(r, "sharecard-history").apply { isDaemon = true }
    }

    fun zones(request: Request): Response {
        if (request.param("refresh") == "1") sources.refresh()
        return Json.obj(
            JSONObject()
                .put("zones", Json.array(sources.zones().map(::zoneJson)))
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
     */
    fun nowPlaying(request: Request): Response {
        val onDevice = access.isLoopback(request.remoteAddress)
        if (request.param("here") == "1") return hereFirst(onDevice)

        // Only a room somebody named is remembered. Pinning whichever room
        // answered would stop "whatever's playing" from following the house.
        val wanted = request.param("zone")?.takeIf { it.isNotBlank() }
        sources.preferredZoneId = wanted
        if (request.param("refresh") == "1") sources.refresh()

        if (wanted == null) {
            if (onDevice) sources.here()?.let { return card(it, onDevice, null) }
            val rooms = sources.rooms()
            if (rooms.count { it.playing?.state?.isPlaying == true } > 1) {
                return Json.obj(chooserJson(rooms, onDevice))
            }
        }

        val playing = if (wanted != null) sources.inZone(wanted) else sources.nowPlaying(null)
        if (playing == null || playing.isEmpty) return nothing(onDevice, wanted)
        return card(playing, onDevice, wanted)
    }

    /**
     * Is it this phone? The page asks this before it lists rooms, because music on
     * the phone must not wait for a discovery sweep. It leaves the remembered room
     * alone, and stands aside when that is a different one.
     */
    private fun hereFirst(onDevice: Boolean): Response {
        val chosen = sources.preferredZoneId
        val playing = if (onDevice) sources.here() else null
        if (playing != null && (chosen == null || chosen == playing.zoneId)) {
            return card(playing, onDevice, chosen)
        }
        return Json.obj(
            JSONObject().put("playing", false).put("grant", grant(onDevice, chosen))
        )
    }

    /**
     * Whether to offer the button that opens Android's permission screen. Only on
     * the device itself, which is the only place it can be granted.
     */
    private fun grant(onDevice: Boolean, zoneId: String?): Boolean =
        onDevice && sources.needsAccess(zoneId)

    private fun card(playing: Playing, onDevice: Boolean, wanted: String?): Response {
        val answer = cardJson(playing)
            .put("notices", Json.strings(sources.notices(onDevice)))
            .put("grant", grant(onDevice, wanted))
        remember(playing.artist, playing.album)
        return Json.obj(answer)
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

    private fun nothing(onDevice: Boolean, wanted: String?): Response = Json.obj(
        JSONObject()
            .put("playing", false)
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

    private fun cardJson(playing: Playing): JSONObject = JSONObject()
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
                .put("canQueue", queue.canQueue(playing.zoneId))
        )
        .putOrNull("album", playing.album)
        .putOrNull("artist", playing.artist)
        .putOrNull("track", playing.track)
        .putOrNull("art", artPath(playing))
        .putOrNull("service", playing.service)

    /** Where the page asks for the cover, or null when the source has none. */
    private fun artPath(playing: Playing): String? =
        playing.artUrl.takeIf { it.isNotEmpty() }?.let(::artLink)
}
