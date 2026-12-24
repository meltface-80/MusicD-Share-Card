package com.musicd.sharecard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The report at /api/debug, which has to survive whatever is wrong. */
class DiagnosticsApiTest {

    @Test
    fun `the diagnostics page carries what the shell knows, crash included`() {
        val api = cardApi(
            TwoRooms().sources(),
            hostNotes = { listOf("Last crash:\njava.lang.IllegalStateException: boom") }
        )
        val app = api.get("/api/debug").json.getJSONArray("app").getString(0)
        assertTrue("the trace must survive to the page: $app", app.contains("boom"))
    }

    @Test
    fun `a shell that throws while reporting does not take the page down`() {
        val api = cardApi(
            TwoRooms().sources(),
            hostNotes = { throw RuntimeException("reading the crash log failed") }
        )
        assertEquals(200, api.get("/api/debug").status)
    }
}
