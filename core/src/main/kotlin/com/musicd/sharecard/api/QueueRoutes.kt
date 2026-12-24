package com.musicd.sharecard.api

import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.lms.LmsQueue
import com.musicd.sharecard.roon.RoonBrowse
import com.musicd.sharecard.source.ZoneRef
import com.musicd.sharecard.str
import org.json.JSONObject

/** Putting a suggested record on the end of a room's queue, for Roon and Lyrion. */
internal class QueueRoutes(
    private val roonBrowse: RoonBrowse?,
    private val lmsQueue: LmsQueue?
) {

    /**
     * Whether this room can be asked at all. The card carries the answer, so the
     * page never has to know which sources have a queue. Keep it in step with
     * [add].
     */
    fun canQueue(zoneId: String): Boolean = when (ZoneRef.sourceOf(zoneId)) {
        ROON -> roonBrowse != null
        LYRION -> lmsQueue != null
        else -> false
    }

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
            else -> Json.error(400, "That room cannot take a queue.")
        }
    }

    private fun answer(queued: Boolean, detail: String): Response =
        Json.obj(JSONObject().put("queued", queued).put("detail", detail))

    private companion object {
        /** The sources that have a queue, by the prefix on their zone ids. */
        const val ROON = "roon"
        const val LYRION = "lyrion"
    }
}
