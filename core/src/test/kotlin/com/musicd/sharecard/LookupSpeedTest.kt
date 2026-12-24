package com.musicd.sharecard

import com.musicd.sharecard.library.atOnce
import com.musicd.sharecard.meta.Metadata
import com.musicd.sharecard.settings.Settings
import com.musicd.sharecard.settings.SettingsStore
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Who waits for whom while a record is looked up: MusicBrainz is slow, and Wikipedia is not. */
class LookupSpeedTest {

    private val musicBrainz = AtomicInteger()
    private val wikipedia = AtomicInteger()

    /** MusicBrainz answers when this is opened. */
    @Volatile private var open = CountDownLatch(0)
    @Volatile private var busy = false

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (path.startsWith("/ws/2/")) {
                    musicBrainz.incrementAndGet()
                    open.await(20, TimeUnit.SECONDS)
                    return if (busy) MockResponse().setResponseCode(503) else MockResponse().setBody(RECORD)
                }
                wikipedia.incrementAndGet()
                return MockResponse().setBody(
                    if ("list=search" in path) """{"query":{"search":[{"title":"Laughing Stock (album)"}]}}"""
                    else """{"extract":"Laughing Stock is the fifth and final studio album by Talk Talk."}"""
                )
            }
        }
        start()
    }

    @After
    fun stop() {
        open.countDown()
        server.shutdown()
    }

    private val base = server.url("/").toString().trimEnd('/')
    private val metadata = Metadata(OkHttpClient(), "test", musicBrainzBase = base, wikipediaBase = base)

    private val settings = SettingsStore.inMemory()

    private fun api() = cardApi(settings = settings, metadata = metadata)

    private val record = mapOf("album" to "Laughing Stock", "artist" to "Talk Talk")

    @Test
    fun `the words are answered while the date is still being looked for`() {
        open = CountDownLatch(1)
        val api = api()
        val from = System.nanoTime()
        val soon = api.get("/api/extras", record + ("soon" to "1")).json
        assertTrue("it waited", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - from) < 3_000)
        assertTrue(soon.getString("bio").contains("Talk Talk"))
        assertTrue(soon.isNull("release"))
        assertFalse("there is more to come", soon.getBoolean("whole"))

        open.countDown()
        val all = api.get("/api/extras", record).json
        assertEquals("1991-09-16", all.getString("release"))
        assertTrue(all.getBoolean("whole"))
        assertEquals("the lookup that was going on is the one waited for", 1, musicBrainz.get())
    }

    @Test
    fun `when both are quick the first answer is the whole of it`() {
        val soon = api().get("/api/extras", record + ("soon" to "1")).json
        assertEquals("1991-09-16", soon.getString("release"))
        assertTrue(soon.getBoolean("whole"))
    }

    @Test
    fun `Wikipedia is not asked when nobody wants its words`() {
        settings.write(Settings(albumReviews = false))
        val answer = api().get("/api/extras", record).json
        assertEquals("1991-09-16", answer.getString("release"))
        assertTrue(answer.isNull("bio"))
        assertEquals(0, wikipedia.get())
    }

    @Test
    fun `what one of them said is kept when the other does not answer`() {
        busy = true
        val first = metadata.extras("Laughing Stock", "Talk Talk")
        assertNotNull(first.album)
        assertFalse(first.whole)
        val asked = wikipedia.get()

        busy = false
        val second = metadata.extras("Laughing Stock", "Talk Talk")
        assertEquals("1991-09-16", second.released)
        assertTrue(second.whole)
        assertEquals("Wikipedia had answered already", asked, wikipedia.get())
    }

    @Test
    fun `the card and the suggestions ask about a record together`() {
        open = CountDownLatch(1)
        val answers = atOnce(listOf(
            { metadata.extras("Laughing Stock", "Talk Talk").artistMbid },
            { metadata.record("Laughing Stock", "Talk Talk")?.artistMbid },
            { Thread.sleep(300); open.countDown(); null }
        ))
        assertEquals(listOf("tt", "tt", null), answers.map { it.getOrThrow() })
        assertEquals(1, musicBrainz.get())
    }

    private companion object {
        const val RECORD = """{"release-groups":[{"id":"rg","score":100,"title":"Laughing Stock",
            "primary-type":"Album","first-release-date":"1991-09-16","tags":[{"name":"post-rock","count":9}],
            "artist-credit":[{"name":"Talk Talk","artist":{"id":"tt","name":"Talk Talk"}}]}]}"""
    }
}
