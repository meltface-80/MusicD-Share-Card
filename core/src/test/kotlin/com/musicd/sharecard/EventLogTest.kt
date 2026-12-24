package com.musicd.sharecard

import com.musicd.sharecard.log.EventLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The log keeps the newest lines up to its limit, and survives a restart. */
class EventLogTest {

    private val dir = Files.createTempDirectory("event-log").toFile()

    private fun log(max: Long = EventLog.MAX_BYTES) = EventLog(dir, max)

    private fun EventLog.text(limit: Long = EventLog.MAX_BYTES) = String(tail(limit))

    private fun onDisk() = dir.listFiles().orEmpty().sumOf { it.length() }

    @Test
    fun `the limit is four megabytes`() {
        assertEquals(4L * 1024 * 1024, EventLog.MAX_BYTES)
    }

    @Test
    fun `the oldest lines go once the limit is reached, and only those`() {
        val log = log(max = 8_000)
        for (i in 1..1_000) {
            log.write('I', "Test", "line $i", null)
            assertTrue("${onDisk()} bytes after line $i", onDisk() <= 8_000)
        }
        val lines = log.text().trim().lines()
        assertTrue(lines.last(), lines.last().endsWith("line 1000"))
        assertFalse(lines.any { it.endsWith("line 1") })
        // Nothing in between has gone, and most of the limit is used.
        val first = lines.first().substringAfter("line ").toInt()
        assertEquals((first..1_000).toList(), lines.map { it.substringAfter("line ").toInt() })
        assertTrue("${onDisk()}", onDisk() > 6_500)
    }

    @Test
    fun `a restart goes on where it left off`() {
        log().write('I', "Test", "before", null)
        log().write('I', "Test", "after", null)
        assertEquals(listOf("before", "after"), log().text().trim().lines().map { it.substringAfter("Test: ") })
        assertEquals("one part for both", 1, dir.listFiles()!!.size)
    }

    @Test
    fun `asked for less than there is, it gives the newest whole lines`() {
        val log = log()
        for (i in 1..50) log.write('I', "Test", "line $i", null)
        val tail = log.text(limit = 200)
        assertTrue("${tail.length}", tail.length in 100..200)
        assertTrue(tail, tail.endsWith("line 50\n"))
        assertTrue(tail, tail.lines().first().matches(Regex("""\d{4}-\d\d-\d\d .* I Test: line \d+""")))
        assertEquals("", log.text(limit = 0))
    }

    @Test
    fun `a fault carries its trace, and only a new line starts at the margin`() {
        log().write('E', "Test", "it broke\nbadly", IllegalStateException("why"))
        val text = log().text()
        assertTrue(text, text.contains("IllegalStateException: why"))
        assertTrue(text, text.contains("EventLogTest"))
        assertTrue(text, text.trim().lines().drop(1).all { it.startsWith("    ") })
    }

    @Test
    fun `what would open something of somebody's is not written down`() {
        val log = log()
        log.write('I', "Http", "POST /api/webhooks?pin=482913 -> 200", null)
        log.write('W', "Discord", "https://discord.com/api/webhooks/1234567890/aB-c_dEf failed", null)
        log.write('I', "Roon", """registered {"core_id":"x","token":"5a5a-secret"}""", null)
        val text = log.text()
        for (secret in listOf("482913", "aB-c_dEf", "5a5a-secret")) assertFalse(text, text.contains(secret))
        assertTrue(text, text.contains("webhooks/1234567890/[hidden] failed"))
        assertTrue(text, text.contains("/api/webhooks?pin=[hidden] -> 200"))
    }

    @Test
    fun `nothing of a sign-in to Spotify is written down`() {
        val log = log()
        for (line in listOf(
            "GET /spotify?code=aaa-S1&state=aaa_S2 from 127.0.0.1 -> 200",
            "https://accounts.spotify.com/authorize?client_id=aaaS3&response_type=code&state=aaaS4",
            "&code_challenge=aaaS5",
            """{"access_token":"aaaS6","expires_in":3600,"refresh_token": "aaaS7"}""",
            "grant_type=refresh_token&refresh_token=aaaS8&code_verifier=aaaS9",
            "Authorization: Bearer aaaS10"
        )) log.write('D', "Web", line, null)
        val text = log.text()
        assertFalse(text, text.contains("aaa"))
        for (kept in listOf("/spotify?code=[hidden]&state=[hidden] from", "response_type=code&", "3600")) {
            assertTrue("$kept in $text", text.contains(kept))
        }
    }

    /** A disk that will not be written to must not stop the app doing what it was doing. */
    @Test
    fun `a log that cannot be written breaks nothing`() {
        val blocked = File(dir, "a-file").apply { writeText("x") }
        val log = EventLog(File(blocked, "log"))
        log.write('I', "Test", "lost", null)
        assertEquals("", String(log.tail()))
    }
}
