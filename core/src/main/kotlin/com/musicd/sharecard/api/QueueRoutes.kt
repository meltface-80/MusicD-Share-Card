package com.musicd.sharecard.api

import com.musicd.sharecard.api.Json.putOrNull
import com.musicd.sharecard.device.DeviceSource
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.lms.LmsQueue
import com.musicd.sharecard.meta.StreamingLinks
import com.musicd.sharecard.roon.RoonBrowse
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.ZoneRef
import com.musicd.sharecard.spotify.Spotify
import com.musicd.sharecard.str
import org.json.JSONObject

/** Putting a suggested record on the end of what is playing: in a Roon or Lyrion room, or on Spotify. */
internal class QueueRoutes(
    private val roonBrowse: RoonBrowse?,
    private val lmsQueue: LmsQueue?,
    private val spotify: Spotify?,
    private val access: Access
) {

    /**
     * Where a record chosen for Spotify is sent, or null where that would be refused and the
     * button had better open Spotify as before.
     */
    fun spotifyZone(request: Request): String? =
        DeviceSource.ZONE_ID.takeIf { spotify?.connected == true && access.mayConfigure(request) }

    /**
     * Whether this room can be asked at all. The card carries the answer, so the
     * page never has to know which sources have a queue. Keep it in step with
     * [add].
     */
    fun canQueue(playing: Playing): Boolean = when (ZoneRef.sourceOf(playing.zoneId)) {
        ROON -> roonBrowse != null
        LYRION -> lmsQueue != null
        // This phone may be playing any app, and only one of them can be added to.
        PHONE, SPOTIFY -> playing.service == StreamingLinks.SPOTIFY && spotify?.connected == true
        else -> false
    }

    /**
     * Whether a record can be started where this room's queue is. Only Spotify is asked for that,
     * and only by the phone itself, which needs no PIN for it.
     */
    fun canPlay(playing: Playing, onDevice: Boolean): Boolean =
        onDevice && ZoneRef.sourceOf(playing.zoneId) in setOf(PHONE, SPOTIFY) && canQueue(playing)

    /** A room whose source has no queue is refused rather than guessed at. */
    fun add(request: Request): Response {
        val body = Json.body(request)
        val album = body.str("album").trim()
        val artist = body.str("artist").trim()
        val zone = body.str("zone").trim()
        if (album.isEmpty()) return Json.error(400, "No album named.")

        return when (ZoneRef.sourceOf(zone)) {
            ROON -> {
                val browse = roonBrowse ?: return Json.error(503, "Roon is not available here.")
                val result = browse.queueAlbum(album, artist, zone)
                answer(result.queued, result.detail)
            }
            LYRION -> {
                val queue = lmsQueue ?: return Json.error(503, "Lyrion is not available here.")
                val result = queue.queueAlbum(album, artist, ZoneRef.rawOf(zone))
                answer(result.queued, result.detail)
            }
            PHONE, SPOTIFY -> {
                val account = spotify?.takeIf { it.connected }
                    ?: return Json.error(503, "Connect Spotify first, in Settings.")
                val result = account.add(album, artist, LibraryRoutes.addressIn(body))
                Json.obj(
                    JSONObject().put("queued", result.queued).put("detail", result.detail)
                        .putOrNull("said", result.said)
                        .putOrNull("partly", result.detail.takeIf { result.queued })
                )
            }
            else -> Json.error(400, "That room cannot take a queue.")
        }
    }

    private fun answer(queued: Boolean, detail: String): Response =
        Json.obj(JSONObject().put("queued", queued).put("detail", detail))

    private companion object {
        /** The sources that have a queue, by the prefix on their zone ids. */
        const val ROON = "roon"
        const val LYRION = "lyrion"
        const val PHONE = "android"
        const val SPOTIFY = "spotify"
    }
}
