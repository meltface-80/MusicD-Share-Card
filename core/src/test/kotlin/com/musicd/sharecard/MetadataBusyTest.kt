package com.musicd.sharecard

import com.musicd.sharecard.meta.Metadata
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A host that did not answer has not said there is nothing.
 *
 * MusicBrainz replies 503 "currently busy" often enough to be seen by hand. That
 * was remembered as "this record has no date" and kept for a week.
 */
class MetadataBusyTest {

    private val server = MockWebServer()

    /** How many more MusicBrainz requests are turned away. */
    private var busy = 0
    private var asked = 0

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (!path.startsWith("/ws/2/release-group/")) return MockResponse().setBody("{}")
                asked++
                if (busy > 0) {
                    busy--
                    return MockResponse().setResponseCode(503).setBody("""{"error":"busy"}""")
                }
                return MockResponse().setBody(SCREAMADELICA)
            }
        }
        server.start()
    }

    @After
    fun stop() = server.shutdown()

    private val host = server.url("/").toString().trimEnd('/')
    private val metadata =
        Metadata(OkHttpClient(), "test/1.0", musicBrainzBase = host, wikipediaBase = host)

    private fun released() = metadata.extras("Screamadelica", "Primal Scream").released

    @Test
    fun `a busy host is asked again`() {
        busy = 1
        assertEquals("1991-09-23", released())
    }

    @Test
    fun `no answer is not kept as an answer`() {
        busy = Int.MAX_VALUE
        assertNull(released())
        val kept = metadata.cachedExtras("Screamadelica", "Primal Scream")
        assertEquals("the page must know that there is more to ask for", false, kept?.whole)

        busy = 0
        assertEquals("1991-09-23", released())
    }

    @Test
    fun `an answer is kept, and not asked for twice`() {
        released()
        val before = asked
        assertEquals("1991-09-23", released())
        assertEquals(before, asked)
    }

    private companion object {
        /** As MusicBrainz sent it on 24 December 2026, less the fields nothing reads. */
        const val SCREAMADELICA = """
            {"count":4,"offset":0,"release-groups":[
              {"id":"48a1839c-f4e0-3223-831f-fc36ca6ff7cf","score":100,"count":19,
               "title":"Screamadelica","first-release-date":"1991-09-23","primary-type":"Album",
               "artist-credit":[{"name":"Primal Scream","artist":
                 {"id":"55704c38-224f-4b75-b29f-d43653f8bc9a","name":"Primal Scream"}}]}]}
        """
    }
}
