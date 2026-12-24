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

/** The genre under the artist, which comes with the row that has the date in it. */
class GenresTest {

    private val server = MockWebServer()
    private var tags = TAGS
    private val asked = ArrayList<String>()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (!path.startsWith("/ws/2/")) return MockResponse().setBody("{}")
                asked += path
                return MockResponse().setBody("""{"release-groups":[$RECORD,"tags":[$tags]}]}""")
            }
        }
        server.start()
    }

    @After
    fun stop() = server.shutdown()

    private val host = server.url("/").toString().trimEnd('/')
    private val metadata = Metadata(OkHttpClient(), "test/1.0", musicBrainzBase = host, wikipediaBase = host)

    @Test
    fun `a card has one broad genre, where the most agreed-on name belongs`() {
        assertEquals("Rock", metadata.extras("Screamadelica", "Primal Scream").genre)
        assertEquals("kept for next time", "Rock", metadata.cachedExtras("Screamadelica", "Primal Scream")?.genre)
    }

    @Test
    fun `the date and the genre are one question`() {
        val extras = metadata.extras("Screamadelica", "Primal Scream")
        assertEquals("1991-09-23", extras.released)
        assertEquals("asked: $asked", 1, asked.size)
    }

    @Test
    fun `what nobody has named has no genre, and is not asked about again for it`() {
        tags = ""
        assertNull(metadata.extras("Screamadelica", "Primal Scream").genre)
        assertEquals("asked: $asked", 1, asked.size)
    }

    @Test
    fun `a style is never what the card says, only the genre it is a style of`() {
        tags = """{"count":2,"name":"rock"},{"count":11,"name":"heavy metal"},
            {"count":7,"name":"nwobhm"},{"count":1,"name":"british"}"""
        assertEquals("Metal", metadata.extras("Screamadelica", "Primal Scream").genre)
    }

    private companion object {
        /** Both as MusicBrainz sent them on 24 December 2026, less what nothing reads. */
        const val RECORD = """{"id":"48a1839c-f4e0-3223-831f-fc36ca6ff7cf","score":100,"title":"Screamadelica",
            "first-release-date":"1991-09-23","primary-type":"Album","artist-credit":[{"artist":
            {"id":"55704c38-224f-4b75-b29f-d43653f8bc9a","name":"Primal Scream"}}]"""
        const val TAGS = """{"count":4,"name":"acid house"},
            {"count":1,"name":"alternative dance"},{"count":2,"name":"alternative rock"},
            {"count":2,"name":"dance"},{"count":4,"name":"electronic"},{"count":2,"name":"experimental"},
            {"count":4,"name":"house"},{"count":1,"name":"madchester"},{"count":5,"name":"rock"}"""
    }
}
