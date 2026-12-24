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

/** The genre under the artist, from the page of the record itself. */
class GenresTest {

    private val server = MockWebServer()
    private var genresAnswer = MockResponse().setBody(GENRES)

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/ws/2/release-group/?query=") -> MockResponse().setBody(SEARCH)
                    path == "/ws/2/release-group/$ID?inc=genres&fmt=json" -> genresAnswer
                    else -> MockResponse().setBody("{}")
                }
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
    fun `a busy host costs the genres and not the date`() {
        genresAnswer = MockResponse().setResponseCode(503)
        val extras = metadata.extras("Screamadelica", "Primal Scream")
        assertEquals("1991-09-23", extras.released)
        assertNull(extras.genre)
        assertNull("not an answer, so asked again next time", metadata.cachedExtras("Screamadelica", "Primal Scream"))
    }

    @Test
    fun `a style is never what the card says, only the genre it is a style of`() {
        genresAnswer = MockResponse().setBody("""{"genres":[{"count":2,"name":"rock"},
            {"count":11,"name":"heavy metal"},{"count":7,"name":"nwobhm"},{"count":1,"name":"british"}]}""")
        assertEquals("Metal", metadata.extras("Screamadelica", "Primal Scream").genre)
    }

    private companion object {
        const val ID = "48a1839c-f4e0-3223-831f-fc36ca6ff7cf"

        /** Both as MusicBrainz sent them on 24 December 2026, less what nothing reads. */
        const val SEARCH = """{"release-groups":[{"id":"$ID","score":100,"title":"Screamadelica",
            "first-release-date":"1991-09-23","primary-type":"Album","artist-credit":[{"artist":
            {"id":"55704c38-224f-4b75-b29f-d43653f8bc9a","name":"Primal Scream"}}]}]}"""
        const val GENRES = """{"genres":[{"count":4,"name":"acid house"},
            {"count":1,"name":"alternative dance"},{"count":2,"name":"alternative rock"},
            {"count":2,"name":"dance"},{"count":4,"name":"electronic"},{"count":2,"name":"experimental"},
            {"count":4,"name":"house"},{"count":1,"name":"madchester"},{"count":5,"name":"rock"}]}"""
    }
}
