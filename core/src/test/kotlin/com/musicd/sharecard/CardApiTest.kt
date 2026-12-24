package com.musicd.sharecard

import com.musicd.sharecard.api.Assets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the api answers before any one subject: which methods a route takes, the
 * page's own files, and the art proxy. Each group of routes has a test beside
 * this one.
 */
class CardApiTest {

    private val assets = Assets { path ->
        when (path) {
            "index.html" -> "<!doctype html><title>Card</title>".toByteArray()
            "app.js" -> "// app".toByteArray()
            else -> null
        }
    }

    private fun api() = TwoRooms().api(assets = assets)

    @Test
    fun `health reports the version the page was served by`() {
        val body = api().get("/api/health").json
        assertTrue(body.getBoolean("ok"))
        assertEquals("1.0.0", body.getString("version"))
    }

    // ------------------------------------------------------------ the page

    @Test
    fun `the root path serves the page`() {
        val response = api().get("/")
        assertEquals(200, response.status)
        assertTrue(response.contentType.startsWith("text/html"))
    }

    @Test
    fun `a file that is not in the bundle is a 404`() {
        assertEquals(404, api().get("/nope.js").status)
    }

    @Test
    fun `a traversing path cannot escape the bundle`() {
        assertEquals(404, api().get("/../../etc/passwd").status)
        assertEquals(404, api().get("/assets/../../secret").status)
    }

    @Test
    fun `the bundled icons are served, so iOS has one to use`() {
        // Without an apple-touch-icon, a Home Screen shows a screenshot or a
        // bare letter.
        val icons = cardApi(
            assets = Assets { path -> if (path.startsWith("icons/")) byteArrayOf(1, 2, 3) else null }
        )
        val response = icons.get("/icons/apple-touch-icon.png")
        assertEquals(200, response.status)
        assertEquals("image/png", response.contentType)
    }

    @Test
    fun `the art route refuses a URL off the local network`() {
        val response = api().get("/api/art", mapOf("u" to "https://example.com/x.jpg"))
        assertEquals(404, response.status)
    }

    // ------------------------------------------------------------- methods

    @Test
    fun `a read route still refuses a POST`() {
        for (path in listOf(
            "/api/now-playing", "/api/zones", "/api/extras", "/api/health",
            "/api/update/status", "/"
        )) {
            assertEquals("$path must refuse a POST", 405, api().post(path).status)
        }
    }

    @Test
    fun `an unknown method is refused outright`() {
        for (method in listOf("PUT", "DELETE")) {
            assertEquals(method, 405, api().send(method, "/api/settings", from = ON_DEVICE).status)
        }
    }
}
