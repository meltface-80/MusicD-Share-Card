package com.musicd.sharecard

import com.musicd.sharecard.library.Normalize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whether two names can be the same act or album. A yes that is too easy puts somebody
 * else's words or records on the card, and it looks like any other card.
 */
class NamesOverlapTest {

    @Test
    fun `a name qualified on the right is the same name`() {
        assertTrue(Normalize.namesOverlap("Jay Z", "Jay Z feat. Alicia Keys"))
        assertTrue(Normalize.namesOverlap("Spiderland", "Spiderland (Slint album)"))
        assertTrue(Normalize.namesOverlap("Abbey Road", "Abbey Road (Remastered)"))
        assertTrue(Normalize.namesOverlap("Talk Talk", "Talk Talk (band)"))
        assertTrue(Normalize.namesOverlap("Slint discography", "Slint"))
    }

    @Test
    fun `a leading article is not a difference`() {
        assertTrue(Normalize.namesOverlap("The Wall", "Wall"))
        assertTrue(Normalize.namesOverlap("The Dark Side of the Moon", "Dark Side of the Moon"))
    }

    @Test
    fun `accents and ligatures fold, because one rule does all the folding`() {
        assertTrue(Normalize.namesOverlap("Bjork", "Björk"))
        assertTrue(Normalize.namesOverlap("Ænima", "AEnima"))
    }

    @Test
    fun `a different act that happens to end the same way is refused`() {
        // The first pair is "who" and "guess who" once the article is off.
        assertFalse(Normalize.namesOverlap("The Who", "The Guess Who"))
        assertFalse(Normalize.namesOverlap("Sabbath", "Black Sabbath"))
        assertFalse(Normalize.namesOverlap("Wings", "Paul McCartney and Wings"))
    }

    // "Jay Z" and "Jay Z feat. Alicia Keys" are one act and have the same shape.
    @Test
    fun `two acts sharing a first word cannot be told apart, and this says so`() {
        assertTrue(Normalize.namesOverlap("Eagles", "Eagles of Death Metal"))
    }

    @Test
    fun `a longer word that merely begins the same is refused`() {
        assertFalse(Normalize.namesOverlap("The Beat", "The Beatles"))
        assertFalse(Normalize.namesOverlap("Low", "Lowlife"))
    }

    // A page title on Wikipedia cannot have a "#": the album is at Number_1_Record.
    @Test
    fun `a hash before a digit is the word number, because Wikipedia has no choice`() {
        assertTrue(Normalize.namesOverlap("Number 1 Record", "#1 Record"))
        assertTrue(Normalize.namesOverlap("#1 Record", "Number 1 Record"))
        assertTrue(Normalize.namesOverlap("Number 1 Crush", "#1 Crush"))
        assertFalse(Normalize.namesOverlap("Number 1 Record", "Number 2 Record"))
    }

    // Only a hash before a digit is a number; this one is a key signature.
    @Test
    fun `a sharp is left alone`() {
        assertEquals("number 1 record", Normalize.text("#1 Record"))
        assertEquals("prelude in c minor", Normalize.text("Prelude in C# Minor"))
        assertFalse(Normalize.text("C# Minor").contains("number"))
    }

    @Test
    fun `a name in another alphabet is itself and no other`() {
        assertTrue(Normalize.namesOverlap("Δρόνια", "δρόνια"))
        assertTrue(Normalize.namesOverlap("ファンタズマ", "ファンタズマ"))
        assertFalse(Normalize.namesOverlap("δρόνια", "ファンタズマ"))
        assertEquals("only the Latin part, where there is one", "borrius1", Normalize.text("ボリウスBORRIUS¹"))
    }

    @Test
    fun `nothing overlaps nothing`() {
        assertFalse(Normalize.namesOverlap("", "Slint"))
        assertFalse(Normalize.namesOverlap("Slint", ""))
        assertFalse(Normalize.namesOverlap("!!!", "???"))
    }

    @Test
    fun `an act is the same one with its The and without it`() {
        assertEquals(Normalize.act("Smashing Pumpkins"), Normalize.act("The Smashing Pumpkins"))
        assertEquals("the", Normalize.act("The The"))
    }

    @Test
    fun `a concert or a collection is known by its name, and an album is not taken for one`() {
        for (title in listOf("OX4_The Best Of", "The End (Live)", "Greatest Hits", "The Complete Recordings")) {
            assertTrue(title, Normalize.isCollection(title))
        }
        for (title in listOf("Alive", "Best Coast", "Hats", "Completely", "Heaven or Las Vegas")) {
            assertFalse(title, Normalize.isCollection(title))
        }
    }
}
