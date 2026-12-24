package com.musicd.sharecard

import com.musicd.sharecard.device.CardFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The name a copied card is kept under, whose ending is what makes it a picture to Android. */
class CardFileTest {

    @Test
    fun `a copied card is always a png, however long the record's name`() {
        val long = "Godspeed_You_Black_Emperor-" + "Lift_Your_Skinny_Fists_".repeat(8) + ".png"
        val name = CardFile.name(long, ".png")
        assertTrue(name, name.endsWith(".png"))
        assertTrue("${name.length}", name.length <= 96)
        assertEquals("Slint-Spiderland.png", CardFile.name("Slint-Spiderland.png", ".png"))
        assertEquals("card.png", CardFile.name("", ".png"))
        assertEquals("card.png", CardFile.name(".png", ".png"))
    }

    @Test
    fun `a diagnostics file ends the way it should whatever it was called`() {
        assertEquals("diagnostics-2026.txt", CardFile.name("diagnostics-2026.txt", ".txt"))
        assertEquals("diagnostics.html.txt", CardFile.name("diagnostics.html", ".txt"))
    }

    @Test
    fun `a name cannot walk out of its folder`() {
        assertEquals("evil.png", CardFile.name("../../files/evil.png", ".png"))
        assertEquals("evil.png", CardFile.name("..\\..\\evil.png", ".png"))
        assertEquals("card.png", CardFile.name("..", ".png"))
        assertFalse(CardFile.name("a b/c:d*e", ".png").contains(Regex("[^A-Za-z0-9._-]")))
    }
}
