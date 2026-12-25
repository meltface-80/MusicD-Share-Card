package com.musicd.sharecard

import com.musicd.sharecard.PlayingOnR7.Companion.R7
import com.musicd.sharecard.device.VolumeWatch
import com.musicd.sharecard.device.VolumeWatch.Level
import com.musicd.sharecard.spotify.SpotifyStore
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** A page with the volume open, and somebody who presses the keys of the phone. The music starts at 40. */
class LoudnessTest {

    private var level = Level(10, 25, isElsewhere = true)

    @Volatile
    private var tell: ((Level) -> Unit)? = null

    private val r7 = PlayingOnR7(volume = VolumeWatch { app, changed ->
        assertEquals("com.spotify.music", app)
        tell = changed
        changed(level)
        Closeable { tell = null }
    }).also { it.buttons() }

    @After
    fun stop() = r7.spotify.stop()

    private fun ask(have: Int? = null, from: String = ON_DEVICE): JSONObject =
        r7.api.get("/api/spotify/volume", have?.let { mapOf("have" to "$it") }.orEmpty(), from).json

    /** Null where the phone does not know. */
    private val JSONObject.volume: Int? get() = if (isNull("volume")) null else getInt("volume")

    /** What a page is told that waits while the keys are pressed. */
    private fun turned(to: Level): JSONObject {
        val have = ask().getInt("have")
        val answer = CompletableFuture.supplyAsync { ask(have) }
        Thread.sleep(100)
        assertFalse("there is nothing to say yet", answer.isDone)
        level = to
        checkNotNull(tell)(to)
        return answer.get(5, TimeUnit.SECONDS).also { assertNotEquals(have, it.getInt("have")) }
    }

    @Test
    fun `the keys of the phone turn the player, and the page hears of each step without Spotify being asked`() {
        r7.spotify.asked.clear()
        assertEquals(40, ask().volume)
        assertEquals(44, turned(Level(11, 25, isElsewhere = true)).volume)
        assertEquals(0, turned(Level(0, 25, isElsewhere = true)).volume)
        assertEquals(100, turned(Level(25, 25, isElsewhere = true)).volume)
        assertEquals(emptyList<String>(), r7.spotify.asked)
    }

    @Test
    fun `what the slider was set to stays, though the phone counts in larger steps`() {
        level = Level(4, 25, isElsewhere = true)
        assertEquals("16 of a hundred, by those steps", 16, ask().volume)
        r7.send("player", "do" to "volume", "to" to "15")
        assertEquals(15, ask().volume)
        assertEquals(20, turned(Level(5, 25, isElsewhere = true)).volume)
    }

    @Test
    fun `what Spotify said is finer than the phone's steps, and stays while it fits`() {
        r7.spotify.player!!.getJSONObject("device").put("volume_percent", 43)
        r7.buttons()
        level = Level(11, 25, isElsewhere = true)
        assertEquals(43, ask().volume)
    }

    @Test
    fun `the same told again is no change`() {
        val have = ask().getInt("have")
        val answer = CompletableFuture.supplyAsync { ask(have) }
        Thread.sleep(100)
        checkNotNull(tell)(level)
        Thread.sleep(100)
        assertFalse(answer.isDone)
        checkNotNull(tell)(Level(9, 25, isElsewhere = true))
        assertEquals(36, answer.get(5, TimeUnit.SECONDS).volume)
    }

    @Test
    fun `what the phone plays itself says nothing about a player across the room`() {
        level = Level(3, 15, isElsewhere = false)
        val here = ask()
        assertTrue(here.getBoolean("follows"))
        assertNull(here.volume)
        r7.spotify.devices = listOf(R7, "Pixel")
        r7.spotify.phones = setOf("Pixel")
        r7.spotify.on("Pixel")
        r7.buttons()
        assertEquals("unless it is that phone", 20, ask().volume)
    }

    @Test
    fun `the diagnostics say what the phone told, and why that is of no use`() {
        ask()
        turned(Level(3, 15, isElsewhere = false))
        val said = r7.api.get("/api/debug", from = ON_DEVICE).body.decodeToString()
        assertTrue(said, "the phone says 10 of 25 elsewhere, and Spotify is on FiiO R7: 40" in said)
        assertTrue(said, "the phone says 3 of 15 here, and Spotify is on FiiO R7: not its volume" in said)
    }

    @Test
    fun `while Spotify is not open on the phone, how loud it is is not known`() {
        assertNull(turned(VolumeWatch.SILENT).volume)
    }

    @Test
    fun `nobody else is told, and nobody waits where the phone tells nothing`() {
        val elsewhere = ask(from = ON_LAN)
        assertFalse(elsewhere.getBoolean("follows"))
        assertNull(elsewhere.volume)
        assertNull("nor is it listened for", tell)
        val signedOut = PlayingOnR7(SpotifyStore.inMemory(), VolumeWatch { _, _ -> Closeable { } })
        for (deaf in listOf(PlayingOnR7(), signedOut)) {
            val said = deaf.api.get("/api/spotify/volume", emptyMap(), ON_DEVICE).json
            assertFalse(said.getBoolean("follows"))
            assertNull(said.volume)
            deaf.spotify.stop()
        }
    }

    @Test
    fun `steps are out of a hundred, and none at all is no volume`() {
        fun percent(step: Int, steps: Int, known: Int? = null) = Level(step, steps, isElsewhere = true).percent(known)
        assertEquals(listOf(0, 7, 53, 100), listOf(0, 1, 8, 15).map { percent(it, 15) })
        assertEquals("43 is between two steps, and one of them is nearer", 43, percent(11, 25, known = 43))
        assertEquals(40, percent(10, 25, known = 43))
        assertNull(percent(0, 0, known = 43))
    }
}
