package com.musicd.sharecard

import com.musicd.sharecard.meta.RefusalReason
import com.musicd.sharecard.meta.Similar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The body of a refused request, made short enough for one line of the diagnostics. */
class RefusalReasonTest {

    private fun reason(body: String?) = RefusalReason.of(body, Similar.MAX_REASON)

    @Test
    fun `a reason is flattened to one line and capped`() {
        val sprawling = "  Bad\n\n  Request:\t the algorithm\r\n  was not found  "
        assertEquals(" (Bad Request: the algorithm was not found)", reason(sprawling))

        assertEquals("", reason(null))
        assertEquals("", reason("   \n  "))

        val long = reason("x".repeat(5000))
        assertTrue(long, long.length <= Similar.MAX_REASON + 4)
        assertTrue(long, long.endsWith("\u2026)"))
    }

    /**
     * What ListenBrainz really sent, as far as "permitted values:". The values after it
     * are made up, because the answer was only ever seen cut short there: what matters
     * is that the markup is gone and that a list of them fits.
     */
    @Test
    fun `the listenbrainz 400 keeps the words that say why`() {
        val observed = "<!doctype html>\n<html lang=en>\n<title>400 Bad Request</title>\n" +
            "<h1>Bad Request</h1>\n<p>1 validation error for SimilarArtistsViewerInput" +
            "<br>algorithm<br>  value is not a valid enumeration member; permitted values: "
        val body = observed +
            "'session_based_days_7_session_300_contribution_5_threshold_10_limit_100', " +
            "'session_based_days_30_session_300_contribution_5_threshold_15_limit_100'\n</p>\n"

        val note = reason(body)

        assertTrue(note, note.contains("permitted values"))
        assertTrue(note, note.contains("algorithm"))
        assertTrue(
            "the cap must leave room for the LIST, not just the word introducing it: $note",
            note.contains("session_based_days_30")
        )
        assertFalse(note, note.contains("<"))
        assertFalse(note, note.contains("doctype"))
    }

    @Test
    fun `a body that is not a document keeps its angle brackets`() {
        val note = reason("""{"error":"expected <artist>, got nothing"}""")
        assertTrue(note, note.contains("<artist>"))
    }

    @Test
    fun `an unclosed angle bracket does not swallow the rest`() {
        val note = reason("<html>the reason is 3 < 4 and nothing closed it")
        assertTrue(note, note.contains("the reason is"))
        assertTrue(note, note.contains("nothing closed it"))
    }
}
