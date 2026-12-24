package com.musicd.sharecard

import com.musicd.sharecard.log.DiagnosticsFile
import com.musicd.sharecard.log.EventLog
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** The file somebody saves and sends on: how things stand, then how they got there. */
class DiagnosticsFileTest {

    private val log = EventLog(Files.createTempDirectory("diagnostics").toFile())

    private fun report() = JSONObject()
        .put("app", JSONArray(listOf("version 1.0.99")))
        .put("zones", JSONArray(listOf(JSONObject().put("name", "Kitchen").put("state", "PLAYING"))))
        .put("ssdp", JSONObject().put("notes", JSONArray(listOf("3 replies"))))

    @Test
    fun `the report comes first and the log after it`() {
        log.write('I', "Test", "something happened", null)
        val text = String(DiagnosticsFile(log, "1.0.99").build(::report))
        assertTrue(text, text.startsWith("MusicD Share Card 1.0.99"))
        for (part in listOf("version 1.0.99", "name: Kitchen, state: PLAYING", "  3 replies")) {
            assertTrue("$part in $text", text.contains(part))
        }
        assertTrue(text, text.indexOf("3 replies") < text.indexOf("something happened"))
    }

    @Test
    fun `it is never over the limit, however long the report or the log`() {
        for (i in 1..2_000) log.write('I', "Test", "line $i", null)
        val file = DiagnosticsFile(log, "1.0.99", maxBytes = 20_000)
        val size = file.build(::report).size
        assertTrue("$size", size in 19_000..20_000)
        val long = JSONObject().put("app", "x".repeat(50_000))
        assertTrue(file.build { long }.size <= 20_000)
        assertTrue("the newest line is always in it", String(file.build { long }).endsWith("line 2000\n"))
    }

    /** A report that cannot be made is when the log is needed most. */
    @Test
    fun `a report that fails still leaves the log`() {
        log.write('E', "Test", "the reason", null)
        val text = String(DiagnosticsFile(log, "1.0.99").build { throw NoClassDefFoundError("Xml") })
        assertTrue(text, text.contains("could not be made"))
        assertTrue(text, text.contains("NoClassDefFoundError: Xml"))
        assertTrue(text, text.contains("the reason"))
    }

    @Test
    fun `no secret is in it`() {
        val text = String(DiagnosticsFile(log, "1").build {
            JSONObject().put("hook", "https://discord.com/api/webhooks/12/s3cret")
        })
        assertFalse(text, text.contains("s3cret"))
    }
}
