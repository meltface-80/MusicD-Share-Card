package com.musicd.sharecard

import com.musicd.sharecard.api.Assets
import com.musicd.sharecard.http.HttpServer
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.sonos.Household
import com.musicd.sharecard.sonos.SonosScan
import com.musicd.sharecard.sonos.SonosSource
import com.musicd.sharecard.source.Sources
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URI

/**
 * An Error must not end the process. `catch (e: Exception)` does not catch one,
 * and a class that fails to initialise throws `NoClassDefFoundError`. A request
 * that meets it is a 500, and the app stays up.
 */
class ErrorEscapeTest {

    private var server: HttpServer? = null

    @After
    fun tearDown() {
        server?.stop()
    }

    private fun household() = Household(
        playerAt = { throw NoClassDefFoundError("com.example.Missing") },
        seedHosts = listOf("10.0.0.1"),
        discover = { emptyList() },
        scan = { SonosScan.Result(emptyList(), emptyList()) }
    )

    @Test
    fun `a player whose class will not load is reported, not fatal`() {
        val h = household()
        h.refresh()
        assertTrue("the household is simply unreachable", !h.reachable)
        assertTrue(
            "and it says what happened: ${h.lastTopologyErrors}",
            h.lastTopologyErrors.any { it.contains("NoClassDefFoundError") }
        )
    }

    @Test
    fun `an unreachable household degrades to an empty answer, not a 500`() {
        val response = cardApi(Sources(listOf(SonosSource(household())))).get("/api/zones")
        assertEquals(200, response.status)
        assertTrue(
            "and there are simply no zones: ${response.text}",
            response.text.contains("\"zones\":[]")
        )
    }

    @Test
    fun `an Error anywhere else in routing becomes a 500, not a dead app`() {
        val api = cardApi(
            assets = Assets { throw NoClassDefFoundError("com.musicd.sharecard.sonos.Xml") }
        )
        val response = api.get("/")
        assertEquals(500, response.status)
        assertTrue(
            "the reply should name what went wrong: ${response.text}",
            response.text.contains("NoClassDefFoundError")
        )
    }

    @Test
    fun `the server survives a handler that throws an Error, and keeps serving`() {
        var thrown = false
        val s = HttpServer(
            { request ->
                if (request.path == "/boom") {
                    thrown = true
                    throw NoClassDefFoundError("com.example.Missing")
                }
                Response.text(200, "still here")
            },
            0, HttpServer.LOOPBACK
        )
        s.start()
        server = s

        assertEquals(500, status(s.rootUrl + "/boom"))
        assertTrue("the handler really did throw", thrown)
        // The worker thread was not killed by it.
        assertEquals(200, status(s.rootUrl + "/fine"))
    }

    private fun status(url: String): Int {
        val connection = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000
            readTimeout = 4000
        }
        return try {
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }
}
