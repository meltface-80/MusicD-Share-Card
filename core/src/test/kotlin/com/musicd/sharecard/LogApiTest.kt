package com.musicd.sharecard

import com.musicd.sharecard.api.Access
import com.musicd.sharecard.api.Diagnostics
import com.musicd.sharecard.api.LogRoutes
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.log.EventLog
import com.musicd.sharecard.sonos.SonosScan
import com.musicd.sharecard.sonos.Ssdp
import com.musicd.sharecard.source.Sources
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The diagnostics file, and what the page writes in the log. */
class LogApiTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var events: EventLog
    private var reports = 0

    @Before
    fun record() {
        events = EventLog(folder.newFolder("log"))
        Log.sink = events
    }

    @After
    fun stopRecording() {
        Log.sink = null
    }

    private val api by lazy { cardApi(events = events) }

    /** The same routes over a network that answers at once, with nothing on it. */
    private val routes by lazy {
        val diagnostics = Diagnostics(
            Sources(emptyList()),
            hostNotes = { reports++; listOf("Last crash: none") },
            searchBySsdp = { Ssdp.Result(emptyList(), emptyList()) },
            searchSubnet = { SonosScan.Result(emptyList(), emptyList()) }
        )
        LogRoutes(diagnostics, events, "1.0.0", Access { "1234" })
    }

    private val asking = Request("GET", "/api/log", emptyMap(), emptyMap(), ByteArray(0), false, ON_DEVICE)

    private fun note(level: String, text: String) =
        JSONObject().put("level", level).put("text", text).toString()

    @Test
    fun `the file carries the report and then what was done`() {
        Log.i("Service", "the service started")
        val response = routes.save(asking)
        assertEquals(200, response.status)
        assertTrue(response.contentType, response.contentType.startsWith("text/plain"))
        val report = response.text.indexOf("Last crash: none")
        assertTrue(response.text, report in 0 until response.text.indexOf("the service started"))
    }

    @Test
    fun `the report on screen is the one in the file`() {
        routes.report(asking)
        routes.save(asking)
        assertEquals("the network was searched twice", 1, reports)
    }

    /** It says what this house has listened to. */
    @Test
    fun `another device needs the PIN for the file`() {
        assertEquals(401, api.get("/api/log").status)
    }

    @Test
    fun `what goes wrong on the page is written down`() {
        assertEquals(200, api.post("/api/log", note("error", "x is not a function"), ON_DEVICE).status)
        val kept = String(events.tail())
        assertTrue(kept, kept.contains(" W Page: x is not a function"))
    }

    @Test
    fun `another device writes nothing in the log`() {
        assertEquals(401, api.post("/api/log", note("error", "from outside")).status)
        assertFalse(String(events.tail()).contains("from outside"))
    }

    @Test
    fun `a line is bounded, and an empty one refused`() {
        api.post("/api/log", note("info", "a".repeat(50_000)), ON_DEVICE)
        assertTrue(events.tail().size < 3_000)
        assertEquals(400, api.post("/api/log", note("info", ""), ON_DEVICE).status)
    }
}
