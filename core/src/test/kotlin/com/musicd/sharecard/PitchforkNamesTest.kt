package com.musicd.sharecard

import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.meta.PitchforkNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The names of acts and albums as Pitchfork's URLs and lists have them. */
class PitchforkNamesTest {

    @Test
    fun `slugs are built the way Pitchfork builds them`() {
        assertEquals("my-bloody-valentine", PitchforkNames.slugify("My Bloody Valentine"))
        assertEquals("channel-orange", PitchforkNames.slugify("channel ORANGE"))
        assertEquals("dont-look-back", PitchforkNames.slugify("Don't Look Back"))
        assertEquals("sign-o-the-times", PitchforkNames.slugify("Sign O' The Times"))
    }

    @Test
    fun `an accent in a name folds the way Pitchfork folds it`() {
        assertEquals("bjork", PitchforkNames.slugify("Björk"))
        assertEquals("sigur-ros", PitchforkNames.slugify("Sigur Rós"))
        assertEquals("aenima", PitchforkNames.slugify("Ænima"))
        // An apostrophe is dropped and leaves no gap.
        assertEquals("dont-smile-at-me", PitchforkNames.slugify("Don't Smile at Me"))
        assertEquals("blowin-up", PitchforkNames.slugify("Blowin' Up"))
        assertEquals("massive-attack", PitchforkNames.slugify("Massive Attack"))
        assertEquals("good-kid-m-a-a-d-city", PitchforkNames.slugify("good kid, m.A.A.d city"))
    }

    @Test
    fun `the artist is recovered from a review slug`() {
        assertEquals(
            "Massive Attack",
            PitchforkNames.artistFromReviewUrl(
                "https://pitchfork.com/reviews/albums/massive-attack-mezzanine/", "Mezzanine"
            )
        )
    }

    @Test
    fun `a feed title that names the artist too still matches the album`() {
        assertTrue(PitchforkNames.titleForms("Bon Iver: SABLE, fABLE").contains("sable fable"))
        assertTrue(PitchforkNames.titleForms("SABLE, fABLE").contains("sable fable"))
        assertTrue(PitchforkNames.titleForms("Björk: Post").contains("post"))
        // The whole title is still one of the forms, for an album with a colon in it.
        assertTrue(
            PitchforkNames.titleForms("Untitled: Unmastered").contains("untitled unmastered")
        )
    }

    // ------------------------------------------------------ the edition suffix

    // A streaming service says "Album (Deluxe Edition)"; the review is of "Album".

    @Test
    fun `an edition the streaming service added is stripped`() {
        assertEquals("Sable, Fable", Normalize.stripEdition("Sable, Fable (Deluxe Edition)"))
        assertEquals("Kid A", Normalize.stripEdition("Kid A [Remastered]"))
        assertEquals("Illmatic", Normalize.stripEdition("Illmatic (Explicit)"))
        assertEquals("Mezzanine", Normalize.stripEdition("Mezzanine (2019 Remaster)"))
        assertEquals("Post", Normalize.stripEdition("Post (Deluxe Edition) [Explicit]"))
    }

    @Test
    fun `a bracket that is part of the title is left alone`() {
        // Taking one of these off would find a different record and show its score.
        assertEquals("Red (Taylor's Version)", Normalize.stripEdition("Red (Taylor's Version)"))
        assertEquals("Bitte Orca", Normalize.stripEdition("Bitte Orca"))
        assertEquals("( )", Normalize.stripEdition("( )"))
        assertEquals("Untitled (Rise)", Normalize.stripEdition("Untitled (Rise)"))
        assertEquals(
            "(What's the Story) Morning Glory?",
            Normalize.stripEdition("(What's the Story) Morning Glory?")
        )
    }

    @Test
    fun `a title that is nothing but an edition keeps its name`() {
        assertEquals("(Deluxe Edition)", Normalize.stripEdition("(Deluxe Edition)"))
    }
}
