package com.musicd.sharecard

import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.Similar
import com.musicd.sharecard.meta.metadataHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A whole lookup of the acts like an act, against one server standing in for ListenBrainz
 * and Deezer.
 *
 * This shows that the requests are right for the documented answers. It cannot show that
 * the real ListenBrainz answers in that shape.
 */
class SimilarTest {

    private val servers = ArrayList<MockWebServer>()

    @After
    fun tearDown() = servers.forEach { it.shutdown() }

    /** A [Similar] whose hosts are one server that answers by path. */
    private fun similar(store: CacheStore = CacheStore.NONE, answer: (String) -> MockResponse): Similar {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answer(request.path.orEmpty())
        }
        server.start()
        servers += server
        val base = server.url("/").toString().trimEnd('/')
        return Similar(metadataHttpClient(), "test", listenBrainz = base, deezer = base, store = store)
    }

    private fun ok(body: String) = MockResponse().setResponseCode(200).setBody(body)
    private fun missing() = MockResponse().setResponseCode(404).setBody("")

    private val listenBrainz = """[{"artist_mbid": "aaaa-1", "name": "Bark Psychosis", "score": 91},
                                   {"artist_mbid": "aaaa-2", "name": "Slint", "score": 88}]"""

    /** Deezer knows Talk Talk as 4050, with these acts beside them. */
    private fun deezer(path: String, vararg related: Pair<Int, String>) = when {
        path.startsWith("/search/artist") -> ok("""{"data": [{"id": 4050, "name": "Talk Talk", "nb_fan": 90000}]}""")
        path.startsWith("/artist/4050/related") ->
            ok("""{"data": [${related.joinToString { """{"id": ${it.first}, "name": "${it.second}"}""" }}]}""")
        else -> missing()
    }

    // ------------------------------------------------------- the two together

    @Test
    fun `an act both services name comes first, with what each of them calls it by`() {
        val acts = similar { path ->
            if (path.startsWith("/similar-artists/json")) ok(listenBrainz)
            else deezer(path, 7 to "The Blue Nile", 8 to "SLINT")
        }.forArtist("Talk Talk", "mbid")
        assertEquals(listOf("Slint", "Bark Psychosis", "The Blue Nile"), acts.map { it.name })
        assertEquals("aaaa-2" to "8", acts[0].mbid to acts[0].deezerId)
    }

    @Test
    fun `either service is enough when the other does not answer`() {
        val lb = similar { if (it.startsWith("/similar-artists/json")) ok(listenBrainz) else missing() }
        assertEquals(listOf("Bark Psychosis", "Slint"), lb.forArtist("Talk Talk", "mbid").map { it.name })
        val dz = similar { path -> deezer(path, 7 to "The Blue Nile") }
        assertEquals(listOf("The Blue Nile"), dz.forArtist("Talk Talk", "mbid").map { it.name })
    }

    @Test
    fun `the act itself is not one of those like it, and there is an end to them`() {
        val many = (1..60).map { it to "Act $it" }.toTypedArray()
        val acts = similar { path -> deezer(path, 4050 to "Talk Talk", *many) }.forArtist("Talk Talk", null)
        assertEquals(Similar.MOST - 1, acts.size)
        assertTrue(acts.none { it.name == "Talk Talk" })
    }

    @Test
    fun `Deezer is asked while the id for ListenBrainz is still being looked for`() {
        val deezerAsked = CountDownLatch(1)
        val acts = similar { path ->
            if (path.startsWith("/search/artist")) deezerAsked.countDown()
            if (path.startsWith("/similar-artists/json")) ok(listenBrainz) else deezer(path, 7 to "The Blue Nile")
        }.forArtist("Talk Talk") { "mbid".takeIf { deezerAsked.await(5, TimeUnit.SECONDS) } }
        assertEquals(3, acts.size)
    }

    @Test
    fun `a ListenBrainz that hangs is not waited for`() {
        val from = System.nanoTime()
        val acts = similar { path ->
            if (path.startsWith("/similar-artists/json")) MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
            else deezer(path, 7 to "The Blue Nile")
        }.forArtist("Talk Talk", "mbid")
        assertEquals(listOf("The Blue Nile"), acts.map { it.name })
        assertTrue("it was waited for", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - from) < 5_000)
    }

    // ----------------------------------------------------------- ListenBrainz

    @Test
    fun `the artist id is what ListenBrainz is asked with`() {
        var asked: String? = null
        similar { path ->
            if (path.startsWith("/similar-artists/json")) asked = path
            missing()
        }.forArtist("Talk Talk", "9a3b-mbid")

        assertTrue("the MusicBrainz id has to be in the query", asked!!.contains("9a3b-mbid"))
        assertTrue("and so does the dataset name", asked!!.contains("algorithm=session_based_days"))
    }

    @Test
    fun `no MusicBrainz id means ListenBrainz is not asked at all`() {
        // An id found by searching for the name could belong to another act.
        var lbCalls = 0
        val similar = similar { path ->
            if (path.startsWith("/similar-artists/json")) lbCalls++
            deezer(path)
        }
        similar.forArtist("Talk Talk", null)
        assertEquals("ListenBrainz must not be asked without an id", 0, lbCalls)
        assertTrue(similar.attempts().any { it.contains("no MusicBrainz id") })
    }

    @Test
    fun `a refusal carries its reason into the diagnostics`() {
        val similar = similar { path ->
            if (path.startsWith("/similar-artists/json")) {
                MockResponse().setResponseCode(400)
                    .setBody("""{"error": "Unknown algorithm: session_based_days_7500"}""")
            } else deezer(path)
        }
        similar.forArtist("Talk Talk", "mbid")

        val note = similar.attempts().first { it.contains("listenbrainz") }
        assertTrue(note, note.contains("HTTP 400"))
        assertTrue("the reason is the whole point", note.contains("Unknown algorithm"))
        assertTrue(note, note.contains("Deezer alone"))
    }

    @Test
    fun `a refusal with no body says only that`() {
        val similar = similar { path -> deezer(path) }
        similar.forArtist("Talk Talk", "mbid")
        val note = similar.attempts().first { it.contains("listenbrainz") }
        assertEquals("listenbrainz(mbid) -> HTTP 404, so Deezer alone", note)
    }

    // ----------------------------------------------------------------- Deezer

    /** Two acts called Sting. Each has the related acts given, by id. */
    private fun stings(fans: Pair<Int, Int>, related: Map<Int, String>) = similar { path ->
        when {
            path.startsWith("/search/artist") -> ok(
                """{"data": [{"id": 111, "name": "Sting", "nb_fan": ${fans.first}},
                             {"id": 222, "name": "Sting", "nb_fan": ${fans.second}}]}"""
            )
            else -> related.entries.firstOrNull { path.startsWith("/artist/${it.key}/related") }
                ?.let { ok("""{"data": [${it.value}]}""") } ?: missing()
        }
    }

    @Test
    fun `a better-known act of the same name wins over the first row`() {
        val acts = stings(12 to 2_400_000, mapOf(
            111 to """{"id": 5, "name": "Somebody Local"}""", 222 to """{"id": 77, "name": "The Police"}"""
        )).forArtist("Sting", null)
        assertEquals(listOf("The Police"), acts.map { it.name })
    }

    @Test
    fun `a candidate with no related acts is not the end of it`() {
        val acts = stings(900 to 400, mapOf(111 to "", 222 to """{"id": 77, "name": "The Police"}"""))
            .forArtist("Sting", null)
        assertEquals(listOf("The Police"), acts.map { it.name })
    }

    @Test
    fun `a Deezer search full of somebody else is refused, not used`() {
        val similar = similar { path ->
            if (path.startsWith("/search/artist")) ok("""{"data": [{"id": 9, "name": "The Guess Who"}]}""")
            else ok("""{"data": [{"id": 1, "name": "Somebody Else"}]}""")
        }
        assertTrue(similar.forArtist("The Who", null).isEmpty())
        assertTrue(similar.attempts().any { it.contains("nobody on Deezer carries that name") })
    }

    @Test
    fun `an act's best known album is asked for by its id on Deezer`() {
        val similar = similar { path ->
            if (path.startsWith("/artist/77/albums")) ok(
                """{"data": [{"title": "Ghost in the Machine", "record_type": "album", "fans": 9},
                             {"title": "Synchronicity (Remastered)", "record_type": "album", "fans": 90}]}"""
            ) else missing()
        }
        assertEquals("Synchronicity", similar.bestKnownAlbum(Similar.Act("The Police", deezerId = "77")))
        assertNull("no id, so nobody to ask about", similar.bestKnownAlbum(Similar.Act("The Police", mbid = "x")))
    }

    // ----------------------------------------------------------- what is kept

    @Test
    fun `an answer is remembered, including an empty one`() {
        var calls = 0
        val similar = similar { path -> calls++; deezer(path) }
        assertTrue(similar.forArtist("Talk Talk", "mbid").isEmpty())
        val afterFirst = calls
        assertTrue(similar.forArtist("Talk Talk", "mbid").isEmpty())
        assertEquals("the empty answer must come off the shelf", afterFirst, calls)
    }

    @Test
    fun `nobody answering is not remembered as nobody being like them`() {
        var busy: MockResponse? = null
        val similar = similar { path -> busy ?: deezer(path, 7 to "The Blue Nile") }
        val quota = ok("""{"error": {"type": "Exception", "message": "Quota limit exceeded", "code": 4}}""")
        for (refusal in listOf(MockResponse().setResponseCode(503), quota)) {
            busy = refusal
            assertTrue(similar.forArtist("Talk Talk", null).isEmpty())
        }
        busy = null
        assertEquals(1, similar.forArtist("Talk Talk", null).size)
    }

    @Test
    fun `what an older version kept is asked for again`() {
        val old = """{"acts":[{"n":"Ozzy Osbourne","m":null,"a":"Bark At The Moon","y":1983}]}"""
        val similar = similar(shelfWith("similar", "talk talk" to old)) { path -> deezer(path, 7 to "The Blue Nile") }
        assertEquals(listOf("The Blue Nile"), similar.forArtist("Talk Talk", null).map { it.name })
        val now = """{"like":[{"n":"Slint","m":null,"d":"8"}]}"""
        val kept = similar(shelfWith("similar", "talk talk" to now)) { missing() }
        assertEquals(listOf(Similar.Act("Slint", null, "8")), kept.forArtist("Talk Talk", null))
    }

    @Test
    fun `nothing is looked up for an artist with no name`() {
        val similar = similar { missing() }
        assertTrue(similar.forArtist("", "mbid").isEmpty())
        assertTrue(similar.forArtist("   ", null).isEmpty())
    }
}
