package com.musicd.sharecard

import com.musicd.sharecard.meta.Metadata
import com.musicd.sharecard.meta.metadataHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The date on a card is the day the record first came out, whatever is playing. The app was
 * seen to say 2004 for Iron Maiden's first album, from another record of the same name.
 */
class OriginalDateTest {

    private val server = MockWebServer()
    private var rows = ""
    private val asked = ArrayList<String>()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl
                if (url?.encodedPath == "/ws/2/release-group/") asked += url.queryParameter("query").orEmpty()
                return MockResponse().setBody("""{"release-groups":[$rows]}""")
            }
        }
        server.start()
    }

    @After
    fun stop() = server.shutdown()

    private val metadata by lazy {
        val base = server.url("/").toString().trimEnd('/')
        Metadata(metadataHttpClient(), "test", musicBrainzBase = base, wikipediaBase = base)
    }

    private fun row(
        id: String, date: String, title: String = "Iron Maiden", act: String = "Iron Maiden",
        type: String = "Album", also: String = ""
    ) = """{"id":"$id","score":100,"title":"$title","first-release-date":"$date","primary-type":"$type",
            "secondary-types":[$also],"artist-credit":[{"artist":{"id":"a-$act","name":"$act"}}]}"""

    private fun released(title: String, artist: String, vararg found: String): Pair<String?, String?> {
        rows = found.joinToString(",")
        return metadata.musicBrainz.release(title, artist).let { it.released to it.group }
    }

    /** The first rows MusicBrainz gives, in its order. */
    @Test
    fun `OBSERVED two collections are listed before the album`() {
        val answer = released(
            "Iron Maiden (2015 Remaster)", "Iron Maiden",
            row("e92a6dba", "2004", also = "\"Compilation\""),
            row("b8117958", "1998", also = "\"Compilation\""),
            row("88a735ad", "1980-04-14"),
            row("c4520d0c", "2011-02-28", title = "Iron Maiden British Metal", type = "", also = "\"Interview\"")
        )
        assertEquals("1980-04-14" to "88a735ad", answer)
    }

    @Test
    fun `the album is not dated by another record of the same name`() {
        val original = row("first", "1980-04-14")
        for (other in listOf(
            row("bootleg", "2004"),
            row("namesake", "1995-06-01"),
            row("collection", "1979", also = "\"Compilation\""),
            row("concert", "1979-05-09", also = "\"Live\""),
            row("single", "1980-02-08", type = "Single"),
            row("longer", "1979-11-09", title = "Iron Maiden: The Early Days"),
            row("somebody", "1970", act = "Iron Maiden Tribute"),
            row("stranger", "1970", act = "The Maidens"),
            row("undated", "")
        )) {
            for (found in listOf(arrayOf(other, original), arrayOf(original, other))) {
                assertEquals(other, "1980-04-14" to "first", released("Iron Maiden", "Iron Maiden", *found))
            }
        }
    }

    /** The date of another record would be a wrong one, however little is known of this. */
    @Test
    fun `a record with no date is not lent one`() {
        assertEquals(null to "first", released("Iron Maiden", "Iron Maiden",
            row("collection", "2004", also = "\"Compilation\""), row("first", "")))
        assertEquals(null to null, released("Iron Maiden", "Iron Maiden", row("stranger", "1970", act = "The Maidens")))
    }

    @Test
    fun `a day is preferred to a year alone in the same year`() {
        assertEquals("1980-04-14" to "first", released("Iron Maiden", "Iron Maiden",
            row("vague", "1980"), row("first", "1980-04-14")))
    }

    @Test
    fun `the years of several records are one question`() {
        rows = listOf(
            row("a", "1983-11-15", "Bark at the Moon", "Ozzy Osbourne"),
            row("b", "2002-01-01", "Bark at the Moon", "Ozzy Osbourne", also = "\"Live\""),
            row("c", "1988-05-17", "Ram It Down", "Judas Priest")
        ).joinToString(",").replace("\"score\":100", "\"score\":41")
        val years = metadata.originalYears(listOf(
            "Bark At The Moon" to "Ozzy Osbourne", "Ram It Down" to "Judas Priest", "Sacred Heart" to "Dio"
        ))
        assertEquals(listOf(1983, 1988, null), years)
        assertEquals(1, asked.size)
        assertEquals(
            """(releasegroup:"Bark At The Moon" AND artist:"Ozzy Osbourne") OR """ +
                """(releasegroup:"Ram It Down" AND artist:"Judas Priest") OR """ +
                """(releasegroup:"Sacred Heart" AND artist:"Dio")""",
            asked.single()
        )
    }
}
