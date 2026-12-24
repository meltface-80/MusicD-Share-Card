package com.musicd.sharecard

import com.musicd.sharecard.PitchforkFixtures.MemoryStore
import com.musicd.sharecard.discover.Alike
import com.musicd.sharecard.discover.GenreLookup
import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.RecordFacts
import com.musicd.sharecard.meta.Similar
import com.musicd.sharecard.meta.metadataHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.URLDecoder

/** Three records like the one that is playing. The rows and votes are ones MusicBrainz sent. */
class AlikeTest {

    private val deezer = MockWebServer()
    private var like = listOf("Judas Priest", "Motörhead", "Saxon", "Dio")
    private val asked = ArrayList<String>()

    init {
        deezer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val rows = when {
                    path.startsWith("/search/artist") -> """{"id": 1, "name": "Iron Maiden"}"""
                    "/related" in path ->
                        like.withIndex().joinToString { (at, name) -> """{"id": ${at + 10}, "name": "$name"}""" }
                    path.startsWith("/artist/10/") -> """{"title": "Painkiller", "record_type": "album", "fans": 9}"""
                    else -> ""
                }
                return MockResponse().setBody("""{"data": [$rows]}""")
            }
        }
        deezer.start()
    }

    @After
    fun stop() = deezer.shutdown()

    private fun row(act: String, title: String, date: String, vararg votes: Pair<String, Int>, type: String = "Album") =
        """{"title":"$title","primary-type":"$type","first-release-date":"$date","artist-credit":[{"name":"$act"}],
            "tags":[${votes.joinToString { """{"name":"${it.first}","count":${it.second}}""" }}]}"""

    private val playing = RecordFacts("1980-04-14", tags = listOf("heavy metal", "nwobhm", "british"))
    private val others = listOf(
        row("Saxon", "Strong Arm of the Law", "1980-10", "heavy metal" to 4, "nwobhm" to 1),
        row("Judas Priest", "Jugulator", "1997-10-16", "heavy metal" to 4, "nwobhm" to 1, "british metal" to 1),
        row("Judas Priest", "Painkiller", "1990-09-03", "heavy metal" to 12, "speed metal" to 3),
        row("Judas Priest", "Nostradamus", "2008-06-16", "opera" to 30, "heavy metal" to 2),
        row("Motörhead", "Rock 'n' Roll", "1987-09-05", "heavy metal" to 8)
    )

    private fun alike(
        store: CacheStore = CacheStore.NONE, musicBrainz: (String) -> List<String>
    ) = alike(store, act = "{}", musicBrainz)

    private fun alike(store: CacheStore = CacheStore.NONE, act: String, musicBrainz: (String) -> List<String>): Alike {
        val base = deezer.url("/").toString().trimEnd('/')
        val similar = Similar(metadataHttpClient(), "test", listenBrainz = base, deezer = base)
        return Alike(similar, GenreLookup({ path ->
            val query = URLDecoder.decode(path, "UTF-8").also { asked += it }
            if (query.startsWith("/ws/2/artist/")) JSONObject(act)
            else JSONObject("""{"release-groups":[${musicBrainz(query).joinToString()}]}""")
        }), store)
    }

    @Suppress("UNUSED_PARAMETER")
    private fun answer(query: String) = others

    @Test
    fun `each act like it gives the album most people file under the same styles, the closest act first`() {
        val records = alike(musicBrainz = ::answer).oneEach("Iron Maiden (2015 Remaster)", "Iron Maiden") { playing }
        assertEquals(
            listOf("Judas Priest" to "Painkiller", "Motörhead" to "Rock 'n' Roll", "Saxon" to "Strong Arm of the Law"),
            records.map { it.artist to it.album }
        )
        assertEquals("the day it first came out", listOf(1990, 1987, 1980), records.map { it.year })
        val search = asked.single()
        assertTrue(search, "tag:(\"heavy metal\" OR \"nwobhm\")" in search)
        assertFalse("where it is from is no style", "british" in search)
    }

    @Test
    fun `more acts are asked about only while there are too few records`() {
        like = (1..20).map { "Act $it" }
        fun albums(query: String, each: Boolean) = like.filter { "\"$it\"" in query }.take(if (each) 8 else 1)
            .map { row(it, "One by $it", "1980", "heavy metal" to 2) }
        for ((each, questions) in listOf(true to 1, false to 3)) {
            asked.clear()
            val engine = alike { albums(it, each) }
            engine.to("Iron Maiden", "Iron Maiden") { playing }
            assertEquals("each=$each", questions, asked.size)
        }
    }

    @Test
    fun `the card stops at three acts, and Discover goes on from there`() {
        like = (1..20).map { "Act $it" }
        val store = MemoryStore()
        val half = { query: String ->
            like.filterIndexed { at, name -> at % 2 == 0 && "\"$name\"" in query }
                .map { row(it, "One by $it", "1980", "heavy metal" to 2) }
        }
        val card = alike(store, half)
        assertEquals(4, card.oneEach("Iron Maiden", "Iron Maiden") { playing }.size)
        assertEquals("four of the first eight are more than the card shows", 1, asked.size)

        val again = alike(store, half)
        assertEquals("known", 4, again.oneEach("Iron Maiden", "Iron Maiden") { error("known") }.size)
        assertEquals(1, asked.size)
        assertEquals(8, again.to("Iron Maiden", "Iron Maiden") { playing }.size)
        assertEquals(3, asked.size)
        assertEquals("what Discover found will do for the card", 8, again.cached("Iron Maiden", "Iron Maiden")?.size)
        again.to("Iron Maiden", "Iron Maiden") { error("known") }
        assertEquals(3, asked.size)
    }

    @Test
    fun `a record nobody has tagged goes by what its act is called, asked for by its id`() {
        val act = """{"id":"im","tags":[{"name":"heavy metal","count":9}]}"""
        val engine = alike { query -> if ("/artist/" in query) listOf() else others }
        val byId = alike(musicBrainz = { others }, act = act)
        val untagged = RecordFacts("1980-04-14", artistMbid = "im")
        assertEquals("Painkiller", byId.oneEach("Iron Maiden", "Iron Maiden") { untagged }.first().album)
        assertTrue("$asked", asked.first().startsWith("/ws/2/artist/im?"))
        assertTrue("$asked", "tag:(\"heavy metal\")" in asked.last())
        // Of a record that is not on file nothing is known, and the acts' best albums will do.
        assertEquals("Nostradamus", engine.oneEach("Demo", "Iron Maiden") { RecordFacts() }.first().album)
    }

    @Test
    fun `the other albums of an act come after the best of everybody`() {
        val albums = alike(musicBrainz = ::answer).to("Iron Maiden", "Iron Maiden") { playing }.map { it.album }
        assertEquals(listOf("Painkiller", "Rock 'n' Roll", "Strong Arm of the Law", "Jugulator", "Nostradamus"), albums)
    }

    @Test
    fun `with nobody to say what is alike the best known albums stand in, and are not kept`() {
        val engine = alike { throw IOException("HTTP 503") }
        val records = engine.to("Iron Maiden", "Iron Maiden") { playing }
        assertEquals(listOf("Judas Priest", "Motörhead", "Saxon"), records.map { it.artist })
        val albums = listOf("Painkiller", null, null)
        assertEquals("one whose album cannot be named keeps its act", albums, records.map { it.album })
        assertNull("Deezer dates the edition it sells", records.first().year)
        assertNull(engine.cached("Iron Maiden", "Iron Maiden"))
    }

    @Test
    fun `without the styles of the record nothing is called alike and kept`() {
        val engine = alike(musicBrainz = ::answer)
        val unknown = engine.to("Iron Maiden", "Iron Maiden") { null }
        assertEquals(listOf("Painkiller", null, null), unknown.map { it.album })
        assertEquals("nobody was asked for albums", 0, asked.size)
        assertEquals("Rock 'n' Roll", engine.to("Iron Maiden", "Iron Maiden") { playing }[1].album)
    }

    @Test
    fun `a record is asked about once, under any of its names, and by any of its editions`() {
        val store = MemoryStore()
        val first = alike(store, ::answer).to("Iron Maiden (2015 Remaster)", "Iron Maiden / Paul Di'Anno") { playing }
        val again = alike(store) { error("nobody should be asked") }
        assertEquals(first.take(3), again.cached("Iron Maiden", "Iron Maiden"))
        assertEquals(first, again.to("Iron Maiden", "Iron Maiden") { playing })
        assertNull(again.cached("Killers", "Iron Maiden"))
    }
}
