package com.musicd.sharecard

import com.musicd.sharecard.NewMusicFixtures.editorial
import com.musicd.sharecard.NewMusicFixtures.newMusic
import com.musicd.sharecard.discover.NewMusic
import com.musicd.sharecard.discover.PlayHistory
import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.library.atOnce
import com.musicd.sharecard.meta.CacheStore
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Discover while it is being filled: what is found first is not held back for what takes longer. */
class DiscoverSpeedTest {

    private val history = PlayHistory.inMemory().also { it.remember("Slowdive", "Souvlaki") }
    private val asked = Collections.synchronizedList(ArrayList<String>())
    private val questions = Collections.synchronizedList(ArrayList<String>())

    /** MusicBrainz answers when this is opened. */
    @Volatile private var open = CountDownLatch(1)
    @Volatile private var busy = false
    private var singles = IntRange.EMPTY

    @After
    fun stop() = open.countDown()

    private fun like(many: Int): CacheStore {
        val records = (1..many).joinToString {
            """{"n":"Act $it","a":"One by $it","d":"1990-09-17","t":["shoegaze"]}"""
        }
        return shelfWith("alike", "slowdive|souvlaki" to "[$records]")
    }

    /** Deezer has one playlist of Shoegaze, with this many records in it. */
    private fun deezer(records: Int) = mapOf(
        "search/playlist" to """{"data":[{"id":1,"title":"Shoegaze","nb_tracks":50}]}""",
        "playlist/1/tracks" to """{"data":[${(1..records).joinToString {
            """{"title":"A Song","artist":{"name":"Band $it"},"album":{"title":"Old $it","cover_big":"https://cdn/$it"}}"""
        }}]}""",
        "listenbrainz" to """{"payload":{"releases":[{"artist_credit_name":"Slowdive","release_name":"New One",
            "release_group_primary_type":"Album","release_date":"2026-09-11"}]}}"""
    )

    private fun musicBrainz(path: String): JSONObject {
        questions += path
        open.await(20, TimeUnit.SECONDS)
        if (busy) throw java.io.IOException("HTTP 503")
        val rows = Regex("Old (\\d+)").findAll(URLDecoder.decode(path, "UTF-8")).map { it.groupValues[1] }
        return JSONObject("""{"release-groups":[${rows.joinToString { n ->
            val type = if (n.toInt() in singles) "Single" else "Album"
            """{"title":"Old $n","primary-type":"$type","first-release-date":"1991","artist-credit":[{"name":"Band $n"}],
                "tags":[{"count":3,"name":"shoegaze"}]}"""
        }}]}""")
    }

    private fun engine(like: Int = 4, filed: Int = 30) = newMusic(
        history, deezer(filed), asked = asked, musicBrainz = ::musicBrainz, alike = NewMusicFixtures.alike(like(like))
    )

    private val shoegaze = Focus.parse("alt:Shoegaze", null)

    @Test
    fun `what is known is shown while MusicBrainz is still being asked, and stays where it is`() {
        val engine = engine()
        val from = System.nanoTime()
        val first = engine.screen(shoegaze, have = 0)
        assertTrue("it waited", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - from) < 5_000)
        assertEquals(listOf("One by 1", "One by 2", "One by 3", "One by 4"), first.picks.map { it.album })
        assertTrue(first.more)

        open.countDown()
        val all = engine.screen(shoegaze)
        assertEquals(NewMusic.WANTED, all.picks.size)
        assertEquals(first.picks, all.picks.take(4))
        assertFalse(all.more)
        assertEquals("and it is remembered", all, engine.screen(shoegaze, have = 0))
    }

    @Test
    fun `somebody who has some of it is answered when there is more, or no more`() {
        val engine = engine(filed = 0)
        val have = engine.screen(shoegaze, have = 0).picks.size
        val answers = atOnce(listOf(
            { engine.screen(shoegaze, have = have) },
            { Thread.sleep(300); open.countDown(); null }
        ))
        val last = answers.first().getOrThrow()!!
        assertEquals(have to false, last.picks.size to last.more)
    }

    @Test
    fun `everybody who asks at the same time is shown the same screen, looked for once`() {
        open.countDown()
        val engine = engine()
        val screens = atOnce(List(4) { { engine.screen(shoegaze) } }).map { it.getOrThrow() }
        assertEquals(1, screens.distinct().size)
        assertEquals(1, asked.count { "search/playlist" in it })
    }

    @Test
    fun `a screen that is full is looked for no further, and one that is not is`() {
        open.countDown()
        engine(like = 30).screen(shoegaze)
        assertEquals("new in the genre, and one helping of what is old", 3, questions.size)
        questions.clear()
        singles = 1..40
        val picks = engine(like = 1, filed = 70).screen(shoegaze).picks
        assertEquals("a second helping, when the first was all singles", NewMusic.WANTED, picks.size)
        assertEquals("Old 41", picks[1].album)
    }

    @Test
    fun `when MusicBrainz does not answer the rest is not asked for, and whoever waits is told`() {
        busy = true
        val engine = engine()
        val have = engine.screen(shoegaze, have = 0).picks.size
        open.countDown()
        var screen = engine.screen(shoegaze, have = have)
        while (screen.more) screen = engine.screen(shoegaze, have = screen.picks.size)
        val once = questions.size
        assertFalse(screen.whole)
        assertEquals("the end of it is still there for them", screen, engine.screen(shoegaze, have = 1))
        assertEquals("one for each place that needs it", 3, once)
        busy = false
        assertTrue("who asks anew is not told how the old one ended", engine.screen(shoegaze).whole)
    }

    @Test
    fun `Refresh does not wait for the one before it, and is not answered with it`() {
        val engine = engine()
        val before = engine.screen(shoegaze, have = 0)
        engine.forget()
        open.countDown()
        val after = engine.screen(shoegaze)
        assertEquals(NewMusic.WANTED, after.picks.size)
        assertTrue("there were enough that had not been seen", after.picks.none { it in before.picks })
        Thread.sleep(200)
        assertEquals(after, engine.screen(shoegaze))
    }

    @Test
    fun `ListenBrainz sends what is new once, for every focus`() {
        open.countDown()
        val engine = engine()
        engine.screen()
        engine.screen(shoegaze)
        history.remember("Low", "Hey What")
        engine.forget()
        engine.screen()
        assertEquals(1, asked.count { "fresh-releases" in it })
    }

    @Test
    fun `the page is told whether there is more to come`() {
        val api = cardApi(newMusic = engine())
        val query = mapOf("with" to "alt:Shoegaze")
        val first = api.get("/api/new", query + ("have" to "0")).json
        assertEquals(4 to true, first.getJSONArray("picks").length() to first.getBoolean("more"))
        assertTrue("nothing has gone wrong yet", first.isNull("notice"))
        open.countDown()
        val all = api.get("/api/new", query).json
        assertEquals(NewMusic.WANTED to false, all.getJSONArray("picks").length() to all.getBoolean("more"))
    }

    @Test
    fun `whoever looks while a screen is being finished gets that screen`() {
        repeat(ROUNDS) {
            val asked = ArrayList<String>()
            val engine = newMusic(PlayHistory.inMemory(), mapOf("editorial/0/releases" to editorial), asked = asked)
            val looks = List(4) { { while (engine.screen(have = 0).more) Thread.onSpinWait() } }
            atOnce(looks).forEach { it.getOrThrow() }
            assertEquals("somebody was sent to look all over again", asked.distinct(), asked)
        }
    }

    private companion object {
        const val ROUNDS = 40
    }
}
