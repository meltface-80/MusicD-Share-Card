package com.musicd.sharecard

import com.musicd.sharecard.webhook.WebhookStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The webhook routes. A webhook URL is a credential: anyone holding it can post
 * to that channel from anywhere. So it goes in once and never comes back out,
 * and changing the list needs the PIN from anywhere but the device itself.
 */
class WebhookApiTest {

    private val store = WebhookStore.inMemory("123456")
    private val api = cardApi(TwoRooms().sources(), webhooks = store)

    private val vinyl =
        """{"name":"Vinyl","url":"https://discord.com/api/webhooks/1234567890/abcdefghijklmnop"}"""
    private val withPin = mapOf("pin" to "123456")

    /** Adds the webhook from the device, and answers with its id. */
    private fun addVinyl(): String {
        api.post("/api/webhooks", vinyl, ON_DEVICE)
        return store.all()[0].id
    }

    @Test
    fun `no route ever hands back a webhook URL`() {
        addVinyl()
        for (path in listOf("/api/webhooks", "/api/setup", "/api/debug")) {
            val body = api.get(path).text
            assertFalse(
                "$path leaked the webhook token: $body",
                body.contains("abcdefghijklmnop")
            )
        }
    }

    @Test
    fun `the listing is masked and says whether this device may configure`() {
        addVinyl()
        val body = api.get("/api/webhooks", from = ON_DEVICE).json
        val first = body.getJSONArray("webhooks").getJSONObject(0)
        assertEquals("Vinyl", first.getString("name"))
        assertTrue(first.getString("masked").contains("1234567890"))
        assertFalse(first.has("url"))
        assertTrue(body.getBoolean("mayConfigure"))
    }

    @Test
    fun `a URL that is not a Discord webhook is refused with a reason`() {
        val response = api.post(
            "/api/webhooks", """{"name":"x","url":"https://example.com/hook"}""", ON_DEVICE
        )
        assertEquals(400, response.status)
        assertTrue(response.text.contains("example.com"))
        assertTrue(store.all().isEmpty())
    }

    // ------------------------------------------------------------- the PIN

    @Test
    fun `the PIN is shown to the device and to nobody else`() {
        val fromDevice = api.get("/api/setup", from = ON_DEVICE).json
        assertEquals("123456", fromDevice.getString("pin"))
        assertTrue(fromDevice.getBoolean("onDevice"))

        val across = api.get("/api/setup", from = ON_LAN).json
        assertTrue("a PIN served to the LAN is decoration", across.isNull("pin"))
        assertFalse(across.getBoolean("mayConfigure"))
    }

    @Test
    fun `the device itself can add a webhook without a PIN`() {
        val response = api.post("/api/webhooks", vinyl, ON_DEVICE)
        assertEquals(200, response.status)
        assertEquals(1, store.all().size)
        assertEquals("Vinyl", store.all()[0].name)
    }

    @Test
    fun `another device cannot add one without the PIN`() {
        assertEquals(401, api.post("/api/webhooks", vinyl, ON_LAN).status)
        assertTrue("nothing may have been stored", store.all().isEmpty())

        assertEquals(200, api.post("/api/webhooks", vinyl, ON_LAN, withPin).status)
        assertEquals(1, store.all().size)
    }

    @Test
    fun `another device cannot remove one without the PIN`() {
        val path = "/api/webhooks/${addVinyl()}"

        assertEquals(401, api.send("DELETE", path, from = ON_LAN).status)
        assertEquals(1, store.all().size)

        assertEquals(200, api.send("DELETE", path, withPin, from = ON_LAN).status)
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `setting a picture is gated like every other change to a webhook`() {
        val refused = api.post(
            "/api/webhooks/${addVinyl()}/avatar", "data:image/png;base64,iVBORw0KGgo=", ON_LAN
        )
        assertEquals(401, refused.status)
    }

    @Test
    fun `posting a card needs no PIN, because that is the everyday action`() {
        // The worst a stranger on the wifi can do with it is post a picture of
        // the owner's own album to the owner's own channel.
        val response = api.post("/api/webhooks/${addVinyl()}/post", from = ON_LAN)
        // Refused for having no card, not for having no PIN.
        assertEquals(400, response.status)
        assertTrue(response.text.contains("No card"))
    }
}
