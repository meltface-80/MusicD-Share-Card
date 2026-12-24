package com.musicd.sharecard

import com.musicd.sharecard.api.CardApi
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.lms.LmsClient
import com.musicd.sharecard.lms.LmsQueue
import com.musicd.sharecard.meta.metadataHttpClient
import com.musicd.sharecard.roon.RoonBrowse
import com.musicd.sharecard.source.ZoneRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Adding a suggestion to a room's queue: which rooms the route sends on, and to
 * whom. Neither Roon nor Lyrion is connected here, so 200 means the room's own
 * library was asked, and 400 means the room cannot take a queue at all.
 */
class QueueApiTest {

    private val roon = cardApi(roonBrowse = RoonBrowse { null })
    private val lyrion = cardApi(lmsQueue = LmsQueue(LmsClient(metadataHttpClient())) { null })

    private fun queue(
        api: CardApi,
        zone: String,
        album: String = "Spiderland",
        from: String = ON_DEVICE
    ): Response =
        api.post("/api/queue", """{"album":"$album","artist":"Slint","zone":"$zone"}""", from)

    @Test
    fun `queueing refuses a GET`() {
        assertEquals(405, roon.get("/api/queue", from = ON_DEVICE).status)
    }

    @Test
    fun `queueing refuses a room whose source has no queue`() {
        val answer = queue(roon, ZoneRef.idFor("Sonos", "Kitchen"))
        assertEquals(400, answer.status)
        assertFalse(
            "a refused room must not be reported as queued",
            answer.text.contains("\"queued\":true")
        )
    }

    @Test
    fun `queueing needs an album`() {
        assertEquals(400, queue(roon, "roon:1", album = "").status)
    }

    @Test
    fun `queueing from another device needs the PIN`() {
        assertEquals(401, queue(roon, "roon:1", from = ON_LAN).status)
    }

    @Test
    fun `a Roon zone with no connection answers rather than throwing`() {
        assertAskedAndRefused(queue(roon, "roon:1"))
    }

    @Test
    fun `a Lyrion room is dispatched to Lyrion, not refused`() {
        assertAskedAndRefused(queue(lyrion, "lyrion:00:04:20:aa:bb:cc"))
    }

    private fun assertAskedAndRefused(answer: Response) {
        assertEquals(200, answer.status)
        assertFalse(answer.json.getBoolean("queued"))
        val detail = answer.json.getString("detail")
        assertTrue(detail, detail.isNotEmpty())
    }

    /** A Lyrion player is named by its MAC address, so its raw id has colons. */
    @Test
    fun `a player id made of colons survives the prefix coming off`() {
        assertEquals("00:04:20:aa:bb:cc", ZoneRef.rawOf("lyrion:00:04:20:aa:bb:cc"))
        assertEquals("lyrion", ZoneRef.sourceOf("lyrion:00:04:20:aa:bb:cc"))
    }
}
