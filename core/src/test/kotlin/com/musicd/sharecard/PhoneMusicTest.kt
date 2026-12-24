package com.musicd.sharecard

import com.musicd.sharecard.device.PhoneMusic
import com.musicd.sharecard.device.SongWatch
import com.musicd.sharecard.device.SongWatch.Heard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** How a page that is open hears that the music on this phone has moved on. */
class PhoneMusicTest {

    private var at = song("Goo 1")
    private var started = 0

    @Volatile
    private var tell: ((Heard) -> Unit)? = null

    /** Tells at once what is on, as the shell does. */
    private val music = PhoneMusic { app, changed ->
        assertNull("whichever app it is", app)
        started++
        tell = changed
        changed(at)
        Closeable { tell = null }
    }

    private fun song(title: String, playing: Boolean = true, app: String = "com.spotify.music") =
        Heard(app, title, playing)

    private fun now() = music.after(null, 0).have

    /** What a page is told that waits with [have] while [happens]. */
    private fun waitingWith(have: Int, happens: () -> Unit): Int {
        val answer = CompletableFuture.supplyAsync { music.after(have, 10_000) }
        // It has begun to wait once it can be told something.
        Thread.sleep(100)
        happens()
        return answer.get(5, TimeUnit.SECONDS).have
    }

    @Test
    fun `whoever waits is told of the next song, and of a pause`() {
        val first = now()
        val second = waitingWith(first) { tell!!(song("Goo 2")) }
        assertNotEquals(first, second)
        assertNotEquals(second, waitingWith(second) { tell!!(song("Goo 2", playing = false)) })
        assertEquals("one ear is enough", 1, started)
    }

    @Test
    fun `the same song told again is no change, whichever app told of another in between`() {
        val have = now()
        tell!!(song("Goo 1"))
        assertEquals(have, music.after(have, 50).have)
        val both = waitingWith(have) { tell!!(song("A podcast", app = "com.example")) }
        val answer = CompletableFuture.supplyAsync { music.after(both, 300) }
        tell!!(song("Goo 1"))
        assertEquals(both, answer.get(5, TimeUnit.SECONDS).have)
    }

    @Test
    fun `it stops listening when nobody waits, and still knows that something changed`() {
        val have = now()
        tell!!(song("Goo 2"))
        assertNull("nobody was waiting", tell)
        at = song("Goo 3")
        assertNotEquals("said at once", have, music.after(have, 10_000).have)
        assertEquals(2, started)
    }

    @Test
    fun `where Android tells nothing, nobody is kept waiting`() {
        val deaf = PhoneMusic(SongWatch.NONE)
        val from = System.nanoTime()
        assertFalse(deaf.after(1, 10_000).follows)
        assertTrue(System.nanoTime() - from < TimeUnit.SECONDS.toNanos(5))
        assertTrue(music.after(null, 0).follows)
    }

    @Test
    fun `once Android does tell, it stops listening when nobody waits, like ever`() {
        var allowed = false
        val late = PhoneMusic { _, changed ->
            if (allowed) Closeable { tell = null }.also { tell = changed } else null
        }
        assertFalse(late.after(null, 0).follows)
        allowed = true
        assertTrue(late.after(null, 0).follows)
        tell!!(song("Goo 2"))
        assertNull("nobody was waiting", tell)
    }

    @Test
    fun `only the page on the phone itself is told, and nobody else is listened for`() {
        val api = cardApi(songWatch = SongWatch { _, changed ->
            started++
            tell = changed
            changed(at)
            Closeable { }
        })
        assertFalse(api.get("/api/changes", from = ON_LAN).json.getBoolean("follows"))
        assertEquals(0, started)

        val first = api.get("/api/changes", from = ON_DEVICE).json
        assertTrue(first.getBoolean("follows"))
        val have = first.getInt("have")
        val next = CompletableFuture.supplyAsync {
            api.get("/api/changes", mapOf("have" to have.toString()), ON_DEVICE).json.getInt("have")
        }
        Thread.sleep(200)
        assertFalse("there is nothing to say yet", next.isDone)
        tell!!(song("Goo 2"))
        assertNotEquals(have, next.get(5, TimeUnit.SECONDS))
    }
}
