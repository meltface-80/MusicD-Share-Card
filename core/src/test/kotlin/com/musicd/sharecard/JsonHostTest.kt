package com.musicd.sharecard

import com.musicd.sharecard.meta.JsonHost
import com.musicd.sharecard.meta.NoAnswer
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/** How a host that is often busy is asked: again, but not for ever. */
class JsonHostTest {

    private var answers = ArrayDeque<MockResponse>()
    private var asked = 0
    private val notes = ArrayList<String>()

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked++
                return answers.removeFirstOrNull() ?: MockResponse().setBody("""{"found":true}""")
            }
        }
        start()
    }

    @After
    fun stop() = server.shutdown()

    private val busy = MockResponse().setResponseCode(503).setHeader("X-RateLimit-Zone", "search").setBody("{}")
    private val slow = MockResponse().setBody("{}").setHeadersDelay(2, TimeUnit.SECONDS)

    private fun host(again: JsonHost.Again?) = JsonHost(
        OkHttpClient(), "test", server.url("/").toString().trimEnd('/'), intervalMs = 0, again = again,
        note = { notes += it }
    )

    private val patient = JsonHost.Again(tries = 4, withinMs = 10_000, eachMs = 300)

    @Test
    fun `one that is busy or hangs is asked again until it answers`() {
        answers = ArrayDeque(listOf(busy, slow, busy))
        assertTrue(host(patient).get("/a")!!.getBoolean("found"))
        assertEquals(4, asked)
        assertTrue("$notes", notes.first().contains("HTTP 503, search"))
        assertTrue("$notes", notes[1].contains("too slow"))
    }

    @Test
    fun `it is given up on after so many tries, or so long`() {
        answers = ArrayDeque(List(20) { busy })
        assertTrue(runCatching { host(patient).get("/a") }.exceptionOrNull() is NoAnswer)
        assertEquals(4, asked)

        asked = 0
        answers = ArrayDeque(List(20) { slow })
        val brief = JsonHost.Again(tries = 20, withinMs = 500, eachMs = 300)
        assertTrue(runCatching { host(brief).get("/a") }.exceptionOrNull() is NoAnswer)
        assertEquals("the second one is still going when the time is up", 2, asked)
        assertTrue("$notes", notes.last().startsWith("no answer"))
    }

    @Test
    fun `other hosts are asked once, and nothing there is an answer`() {
        answers = ArrayDeque(listOf(busy))
        assertTrue(runCatching { host(null).get("/a") }.exceptionOrNull() is NoAnswer)
        assertEquals(1, asked)
        answers = ArrayDeque(listOf(MockResponse().setResponseCode(404)))
        assertNull(host(patient).get("/a"))
        assertEquals(2, asked)
    }

    @Test
    fun `one that cannot be reached at all is not asked again`() {
        val nowhere = JsonHost(OkHttpClient(), "test", "http://127.0.0.1:1", 0, patient) { notes += it }
        assertTrue(runCatching { nowhere.get("/a") }.exceptionOrNull() is NoAnswer)
        assertEquals("$notes", 1, notes.size)
    }
}
