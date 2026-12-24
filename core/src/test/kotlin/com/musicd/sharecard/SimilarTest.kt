package com.musicd.sharecard

import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.Similar
import com.musicd.sharecard.meta.metadataHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * A whole lookup of acts to hear next, against one server standing in for
 * ListenBrainz, MusicBrainz and Deezer.
 *
 * This shows that the requests and the fallback are right for the documented answers.
 * It cannot show that the real ListenBrainz answers in that shape.
 */
class SimilarTest {

    private val servers = ArrayList<MockWebServer>()

    @After
    fun tearDown() = servers.forEach { it.shutdown() }

    /** A [Similar] whose three hosts are one server that answers by path. */
    private fun similar(
        store: CacheStore = CacheStore.NONE,
        years: (List<Pair<String, String>>) -> List<Int?> = { it.map { null } },
        answer: (String) -> MockResponse
    ): Similar {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answer(request.path.orEmpty())
        }
        server.start()
        servers += server
        val base = server.url("/").toString().trimEnd('/')
        return Similar(
            metadataHttpClient(), "test",
            listenBrainz = base, musicBrainz = base, deezer = base, store = store, originalYears = years
        )
    }

    private fun ok(body: String) = MockResponse().setResponseCode(200).setBody(body)
    private fun missing() = MockResponse().setResponseCode(404).setBody("")

    private val listenBrainzAnswer = """
        [
          {"artist_mbid": "aaaa-1", "name": "Bark Psychosis", "score": 91},
          {"artist_mbid": "aaaa-2", "name": "Slint", "score": 88}
        ]
    """.trimIndent()

    /** A studio album and a later one, with an older single and an older live record. */
    private fun releaseGroups(first: String, firstYear: String) = """
        {"release-groups": [
          {"title": "$first", "first-release-date": "$firstYear",
           "primary-type": "Album", "secondary-types": []},
          {"title": "Later One", "first-release-date": "2001-05-05",
           "primary-type": "Album", "secondary-types": []},
          {"title": "An Early Single", "first-release-date": "1977-01-01",
           "primary-type": "Single", "secondary-types": []},
          {"title": "A Live Record", "first-release-date": "1979-01-01",
           "primary-type": "Album", "secondary-types": ["Live"]}
        ]}
    """.trimIndent()

    // ----------------------------------------------------------- ListenBrainz

    @Test
    fun `ListenBrainz answers and each act gets its earliest studio album`() {
        val similar = similar { path ->
            when {
                path.startsWith("/similar-artists/json") -> ok(listenBrainzAnswer)
                path.startsWith("/ws/2/release-group") && path.contains("aaaa-1") ->
                    ok(releaseGroups("Hex", "1994-02-14"))
                path.startsWith("/ws/2/release-group") && path.contains("aaaa-2") ->
                    ok(releaseGroups("Spiderland", "1991-03-27"))
                else -> missing()
            }
        }

        val acts = similar.forArtist("Talk Talk", "the-real-mbid")
        assertEquals(listOf("Bark Psychosis", "Slint"), acts.map { it.name })
        assertEquals(listOf("Hex", "Spiderland"), acts.map { it.album })
        assertEquals(listOf(1994, 1991), acts.map { it.year })
        assertTrue(similar.attempts().any { it.contains("listenbrainz") })
    }

    @Test
    fun `the artist id is what ListenBrainz is asked with`() {
        var asked: String? = null
        similar { path ->
            if (path.startsWith("/similar-artists/json")) {
                asked = path
                ok(listenBrainzAnswer)
            } else ok("""{"release-groups": []}""")
        }.forArtist("Talk Talk", "9a3b-mbid")

        assertTrue("the MusicBrainz id has to be in the query", asked!!.contains("9a3b-mbid"))
        assertTrue("and so does the dataset name", asked!!.contains("algorithm="))
    }

    @Test
    fun `an act whose records cannot be named keeps its name`() {
        val acts = similar { path ->
            if (path.startsWith("/similar-artists/json")) ok(listenBrainzAnswer) else missing()
        }.forArtist("Talk Talk", "mbid")

        assertEquals(listOf("Bark Psychosis", "Slint"), acts.map { it.name })
        assertEquals(listOf(null, null), acts.map { it.album })
    }

    @Test
    fun `no MusicBrainz id means ListenBrainz is not asked at all`() {
        // An id found by searching for the name could belong to another act.
        var lbCalls = 0
        val similar = similar { path ->
            when {
                path.startsWith("/similar-artists/json") -> { lbCalls++; ok(listenBrainzAnswer) }
                path.startsWith("/search/artist") ->
                    ok("""{"data": [{"id": 4050, "name": "Talk Talk"}]}""")
                path.startsWith("/artist/4050/related") -> ok("""{"data": []}""")
                else -> missing()
            }
        }

        similar.forArtist("Talk Talk", null)
        assertEquals("ListenBrainz must not be asked without an id", 0, lbCalls)
        assertTrue(similar.attempts().any { it.contains("no MusicBrainz id") })
    }

    // ------------------------------------------------- when ListenBrainz refuses

    /** ListenBrainz answers [refusal], and Deezer knows the act and nobody like it. */
    private fun refusedBy(refusal: () -> MockResponse) = similar { path ->
        when {
            path.startsWith("/similar-artists/json") -> refusal()
            path.startsWith("/search/artist") ->
                ok("""{"data": [{"id": 4050, "name": "Talk Talk", "nb_fan": 900}]}""")
            path.startsWith("/artist/4050/related") -> ok("""{"data": []}""")
            else -> missing()
        }
    }

    @Test
    fun `a refusal carries its reason into the diagnostics`() {
        val similar = refusedBy {
            MockResponse()
                .setResponseCode(400)
                .setBody("""{"error": "Unknown algorithm: session_based_days_7500"}""")
        }
        similar.forArtist("Talk Talk", "mbid")

        val note = similar.attempts().first { it.contains("listenbrainz") }
        assertTrue(note, note.contains("HTTP 400"))
        assertTrue("the reason is the whole point", note.contains("Unknown algorithm"))
        assertTrue(note, note.contains("falling through"))
    }

    @Test
    fun `a refusal with no body reads exactly as it always did`() {
        val similar = refusedBy(::missing)
        similar.forArtist("Talk Talk", "mbid")

        val note = similar.attempts().first { it.contains("listenbrainz") }
        assertEquals("listenbrainz(mbid) -> HTTP 404, falling through to Deezer", note)
    }

    @Test
    fun `a refused MusicBrainz page is never read as releases`() {
        val similar = similar { path ->
            when {
                path.startsWith("/similar-artists/json") -> ok(listenBrainzAnswer)
                // A refusal with a body, and a body that would pass for an answer.
                path.startsWith("/ws/2/release-group") -> MockResponse()
                    .setResponseCode(404)
                    .setBody("""{"release-groups": [{"title": "Not An Album",
                                  "first-release-date": "1990-01-01",
                                  "primary-type": "Album", "secondary-types": []}]}""")
                else -> missing()
            }
        }
        val acts = similar.forArtist("Talk Talk", "mbid")
        assertEquals(listOf("Bark Psychosis", "Slint"), acts.map { it.name })
        assertTrue(
            "a refused page must not become an album",
            acts.none { it.album == "Not An Album" }
        )
    }

    // ----------------------------------------------------------------- Deezer

    @Test
    fun `Deezer answers when ListenBrainz does not`() {
        val similar = similar { path ->
            when {
                path.startsWith("/similar-artists/json") ->
                    MockResponse().setResponseCode(400).setBody("unknown algorithm")
                path.startsWith("/search/artist") ->
                    ok("""{"data": [{"id": 4050, "name": "Talk Talk", "nb_fan": 90000}]}""")
                path.startsWith("/artist/4050/related") ->
                    ok("""{"data": [{"id": 77, "name": "Bark Psychosis"}]}""")
                path.startsWith("/artist/77/albums") -> ok(
                    """{"data": [
                         {"title": "Blue Room", "release_date": "1992-01-01",
                          "record_type": "single"},
                         {"title": "Hex", "release_date": "1994-02-14",
                          "record_type": "album"},
                         {"title": "Codename Dustsucker", "release_date": "2004-09-06",
                          "record_type": "album"}
                       ]}"""
                )
                else -> missing()
            }
        }

        val acts = similar.forArtist("Talk Talk", "mbid")
        assertEquals(listOf("Bark Psychosis"), acts.map { it.name })
        assertEquals("Hex", acts[0].album)
        assertNull("Deezer dates the edition it sells, so its year is not shown", acts[0].year)
        assertTrue(
            "the diagnostics have to say the first one fell through",
            similar.attempts().any { it.contains("falling through") }
        )
    }

    private val ozzy = { path: String ->
        when {
            path.startsWith("/search/artist") -> ok("""{"data": [{"id": 1, "name": "Iron Maiden"}]}""")
            path.startsWith("/artist/1/related") -> ok("""{"data": [{"id": 2, "name": "Ozzy Osbourne"}]}""")
            path.startsWith("/artist/2/albums") -> ok(
                """{"data": [{"title": "Bark At The Moon (Expanded Edition)", "release_date": "1992-01-01",
                              "record_type": "album"}]}"""
            )
            else -> missing()
        }
    }

    @Test
    fun `OBSERVED a reissue on Deezer is suggested as the record it is of, and by its year`() {
        val asked = ArrayList<Pair<String, String>>()
        val act = similar(years = { asked += it; listOf(1983) }, answer = ozzy).forArtist("Iron Maiden", null).single()
        assertEquals("Bark At The Moon" to 1983, act.album to act.year)
        assertEquals(listOf("Bark At The Moon" to "Ozzy Osbourne"), asked)
    }

    @Test
    fun `years nobody could be asked for are left out and asked for again`() {
        var tries = 0
        val similar = similar(years = { if (tries++ == 0) throw IOException("busy") else listOf(1983) }, answer = ozzy)
        assertEquals(listOf(null, 1983, 1983), List(3) { similar.forArtist("Iron Maiden", null).single().year })
        assertEquals("a whole answer is kept", 2, tries)
    }

    @Test
    fun `suggestions kept by a version that showed Deezer's years are not used`() {
        val old = """[{"n":"Ozzy Osbourne","m":null,"a":"Bark At The Moon (Expanded Edition)","y":1992}]"""
        val kept = shelfWith("similar", "iron maiden" to old)
        assertNull(similar(kept, answer = ozzy).cachedForArtist("Iron Maiden"))
    }

    @Test
    fun `a better-known act of the same name wins over the first row`() {
        var relatedAskedOf: String? = null
        val similar = similar { path ->
            when {
                path.startsWith("/similar-artists/json") -> missing()
                path.startsWith("/search/artist") -> ok(
                    """{"data": [
                         {"id": 111, "name": "Sting", "nb_fan": 12},
                         {"id": 222, "name": "Sting", "nb_fan": 2400000}
                       ]}"""
                )
                path.startsWith("/artist/222/related") -> {
                    relatedAskedOf = "222"
                    ok("""{"data": [{"id": 77, "name": "The Police"}]}""")
                }
                path.startsWith("/artist/111/related") -> {
                    relatedAskedOf = "111"
                    ok("""{"data": []}""")
                }
                path.startsWith("/artist/77/albums") -> ok(
                    """{"data": [{"title": "Outlandos d'Amour", "release_date": "1978-11-02",
                                  "record_type": "album"}]}"""
                )
                else -> missing()
            }
        }

        val acts = similar.forArtist("Sting", null)
        assertEquals(listOf("The Police"), acts.map { it.name })
        assertEquals("222", relatedAskedOf)
    }

    @Test
    fun `a candidate with no related acts is not the end of it`() {
        val acts = similar { path ->
            when {
                path.startsWith("/similar-artists/json") -> missing()
                path.startsWith("/search/artist") -> ok(
                    """{"data": [
                         {"id": 111, "name": "Sting", "nb_fan": 900},
                         {"id": 222, "name": "Sting", "nb_fan": 400}
                       ]}"""
                )
                path.startsWith("/artist/111/related") -> ok("""{"data": []}""")
                path.startsWith("/artist/222/related") ->
                    ok("""{"data": [{"id": 77, "name": "The Police"}]}""")
                path.startsWith("/artist/77/albums") -> ok(
                    """{"data": [{"title": "Ghost in the Machine", "release_date": "1981-10-02",
                                  "record_type": "album"}]}"""
                )
                else -> missing()
            }
        }.forArtist("Sting", null)
        assertEquals(listOf("The Police"), acts.map { it.name })
    }

    @Test
    fun `a Deezer search full of somebody else is refused, not used`() {
        val similar = similar { path ->
            when {
                path.startsWith("/similar-artists/json") -> missing()
                path.startsWith("/search/artist") ->
                    ok("""{"data": [{"id": 9, "name": "The Guess Who"}]}""")
                else -> ok("""{"data": [{"id": 1, "name": "Somebody Else"}]}""")
            }
        }

        assertTrue(similar.forArtist("The Who", "mbid").isEmpty())
        assertTrue(
            similar.attempts().any { it.contains("nobody on Deezer carries that name") }
        )
    }

    // ---------------------------------------------------------- the row itself

    @Test
    fun `the row is three acts, not five`() {
        val many = (1..8).joinToString(",") {
            """{"artist_mbid": "id-$it", "name": "Act $it"}"""
        }
        val acts = similar { path ->
            if (path.startsWith("/similar-artists/json")) ok("[$many]") else missing()
        }.forArtist("Talk Talk", "mbid")
        assertEquals(3, acts.size)
    }

    @Test
    fun `an answer is remembered, including an empty one`() {
        var calls = 0
        val similar = similar {
            calls++
            missing()
        }

        assertTrue(similar.forArtist("Talk Talk", "mbid").isEmpty())
        val afterFirst = calls
        assertTrue(similar.forArtist("Talk Talk", "mbid").isEmpty())
        assertEquals("the empty answer must come off the shelf", afterFirst, calls)
    }

    @Test
    fun `nothing is looked up for an artist with no name`() {
        val similar = similar { missing() }
        assertTrue(similar.forArtist("", "mbid").isEmpty())
        assertTrue(similar.forArtist("   ", null).isEmpty())
    }
}
