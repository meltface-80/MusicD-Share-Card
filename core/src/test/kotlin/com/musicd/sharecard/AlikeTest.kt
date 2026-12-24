package com.musicd.sharecard

import com.musicd.sharecard.PitchforkFixtures.MemoryStore
import com.musicd.sharecard.discover.Alike
import com.musicd.sharecard.discover.GenreLookup
import com.musicd.sharecard.meta.CacheStore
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

    private val playing =
        row("Iron Maiden", "Iron Maiden", "1980-04-14", "heavy metal" to 9, "nwobhm" to 4, "british" to 3)
    private val others = listOf(
        row("Saxon", "Strong Arm of the Law", "1980-10", "heavy metal" to 4, "nwobhm" to 1),
        row("Judas Priest", "Jugulator", "1997-10-16", "heavy metal" to 4, "nwobhm" to 1, "british metal" to 1),
        row("Judas Priest", "Painkiller", "1990-09-03", "heavy metal" to 12, "speed metal" to 3),
        row("Judas Priest", "Nostradamus", "2008-06-16", "opera" to 30, "heavy metal" to 2),
        row("Motörhead", "Rock 'n' Roll", "1987-09-05", "heavy metal" to 8)
    )

    private fun alike(store: CacheStore = CacheStore.NONE, musicBrainz: (String) -> List<String>): Alike {
        val base = deezer.url("/").toString().trimEnd('/')
        val similar = Similar(metadataHttpClient(), "test", listenBrainz = base, deezer = base)
        return Alike(similar, GenreLookup({ path ->
            val query = URLDecoder.decode(path, "UTF-8").also { asked += it }
            JSONObject("""{"release-groups":[${musicBrainz(query).joinToString()}]}""")
        }), store)
    }

    private fun answer(query: String) = if ("releasegroup:" in query) listOf(playing) else others

    @Test
    fun `each act like it gives the album most people file under the same styles, the closest act first`() {
        val records = alike(musicBrainz = ::answer).oneEach("Iron Maiden (2015 Remaster)", "Iron Maiden", null)
        assertEquals(
            listOf("Judas Priest" to "Painkiller", "Motörhead" to "Rock 'n' Roll", "Saxon" to "Strong Arm of the Law"),
            records.map { it.artist to it.album }
        )
        assertEquals("the day it first came out", listOf(1990, 1987, 1980), records.map { it.year })
        val search = asked.single { "releasegroup:" !in it }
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
            val engine = alike { if ("releasegroup:" in it) listOf(playing) else albums(it, each) }
            engine.to("Iron Maiden", "Iron Maiden", null)
            assertEquals("each=$each", questions, asked.count { "releasegroup:" !in it })
        }
    }

    @Test
    fun `the other albums of an act come after the best of everybody`() {
        val albums = alike(musicBrainz = ::answer).to("Iron Maiden", "Iron Maiden", null).map { it.album }
        assertEquals(listOf("Painkiller", "Rock 'n' Roll", "Strong Arm of the Law", "Jugulator", "Nostradamus"), albums)
    }

    @Test
    fun `with nobody to say what is alike the best known albums stand in, and are not kept`() {
        val engine = alike { throw IOException("HTTP 503") }
        val records = engine.to("Iron Maiden", "Iron Maiden", null)
        assertEquals(listOf("Judas Priest", "Motörhead", "Saxon"), records.map { it.artist })
        val albums = listOf("Painkiller", null, null)
        assertEquals("one whose album cannot be named keeps its act", albums, records.map { it.album })
        assertNull("Deezer dates the edition it sells", records.first().year)
        assertNull(engine.cached("Iron Maiden", "Iron Maiden"))
    }

    @Test
    fun `without the styles of the record nothing is called alike and kept`() {
        var up = false
        val engine = alike { query ->
            if (!up && "releasegroup:" in query) throw IOException("HTTP 503")
            answer(query)
        }
        assertEquals(listOf("Painkiller", null, null), engine.to("Iron Maiden", "Iron Maiden", null).map { it.album })
        up = true
        assertEquals("Rock 'n' Roll", engine.to("Iron Maiden", "Iron Maiden", null)[1].album)
    }

    @Test
    fun `a record is asked about once, under any of its names, and by any of its editions`() {
        val store = MemoryStore()
        val first = alike(store, ::answer).to("Iron Maiden (2015 Remaster)", "Iron Maiden / Paul Di'Anno", null)
        val again = alike(store) { error("nobody should be asked") }
        assertEquals(first.take(3), again.cached("Iron Maiden", "Iron Maiden"))
        assertEquals(first, again.to("Iron Maiden", "Iron Maiden", null))
        assertNull(again.cached("Killers", "Iron Maiden"))
    }
}
