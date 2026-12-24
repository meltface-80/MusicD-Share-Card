package com.musicd.sharecard

import com.musicd.sharecard.meta.Metadata
import com.musicd.sharecard.meta.MusicBrainz
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The genres under the artist, from the page of the record itself. */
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
    fun `the most agreed-on come first, four at most, written as a card writes them`() {
        val genres = metadata.extras("Screamadelica", "Primal Scream").genres
        assertEquals(listOf("Rock", "Acid House", "Electronic", "House"), genres)
        assertEquals("kept for next time", genres, metadata.cachedExtras("Screamadelica", "Primal Scream")?.genres)
    }

    @Test
    fun `a busy host costs the genres and not the date`() {
        genresAnswer = MockResponse().setResponseCode(503)
        val extras = metadata.extras("Screamadelica", "Primal Scream")
        assertEquals("1991-09-23", extras.released)
        assertEquals(emptyList<String>(), extras.genres)
        assertNull("not an answer, so asked again next time", metadata.cachedExtras("Screamadelica", "Primal Scream"))
    }

    @Test
    fun `names are capitalised and initials stay initials`() {
        assertEquals("Alternative/Indie Rock", MusicBrainz.titleCase("alternative/indie rock"))
        assertEquals("Neo-Psychedelia", MusicBrainz.titleCase("neo-psychedelia"))
        assertEquals("Contemporary R&B", MusicBrainz.titleCase("contemporary r&b"))
        assertEquals("UK Garage", MusicBrainz.titleCase("uk garage"))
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
