package com.musicd.sharecard

import com.musicd.sharecard.discover.NewMusic
import com.musicd.sharecard.discover.Shares
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who comes next on a screen that several places are filling. */
class SharesTest {

    private fun shares(limit: Int, places: Int, vararg seen: String) = Shares(limit, places, seen.toSet())

    /** Records by acts called "a1", "a2" and so on. */
    private fun by(name: String, many: Int) = (1..many).map { pick("$name$it") }

    private fun pick(act: String, album: String = "One") =
        NewMusic.Pick(act, album, released = "", art = null, why = "", heard = false)

    private fun Shares.more() = next().joinToString(" ") { it.artist }

    @Test
    fun `places take turns, and one that is out of records drops out`() {
        val shares = shares(6, 2)
        shares.add(0, by("a", 2))
        shares.add(1, by("b", 9))
        assertEquals("a1 b1 a2 b2 b3 b4", shares.more())
        assertTrue(shares.isFull)
        assertEquals("", shares.more())
    }

    @Test
    fun `a quick place keeps to its share until it is known what the others have`() {
        val shares = shares(6, 3)
        shares.add(0, by("a", 9))
        assertEquals("a1 a2", shares.more())
        assertEquals("nothing has changed", "", shares.more())
        shares.add(1, emptyList())
        assertEquals("half of it, now that there are two", "a3", shares.more())
        shares.add(2, by("c", 2))
        assertEquals("c1 c2 a4", shares.more())
        assertTrue(shares.isFull)
    }

    @Test
    fun `an act is there once, and does not use up the turn of its place`() {
        val shares = shares(4, 2)
        shares.add(0, listOf(pick("Low"), pick("Lush")))
        shares.add(1, listOf(pick("low", "Another"), pick("Slint"), pick("SLINT", "Tweez")))
        assertEquals("Low Slint Lush", shares.more())
        assertFalse(shares.isFull)
        shares.add(1, by("b", 9))
        assertEquals("a place can find more later", "b1", shares.more())
    }

    @Test
    fun `what was seen before comes only when there is nothing else`() {
        val shares = shares(3, 2, "a1|one", "b1|one")
        shares.add(0, by("a", 2))
        shares.add(1, by("b", 1))
        assertEquals("a2", shares.more())
        shares.addSeen()
        assertEquals("a1 b1", shares.more())
    }
}
