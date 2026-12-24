package com.musicd.sharecard

import com.musicd.sharecard.meta.FileCacheStore
import com.musicd.sharecard.meta.Reviews
import com.musicd.sharecard.settings.FileSettingsStore
import com.musicd.sharecard.settings.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Which review sources are on, and the links to AllMusic.
 *
 * A record's own sources are on to begin with, unlike rooms and streaming services,
 * because the card has always drawn them.
 */
class ReviewsTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `the record's own sources are on, the artist's are not`() {
        val fresh = Settings()
        assertTrue(fresh.reviewEnabled(Reviews.WIKIPEDIA))
        assertTrue(fresh.reviewEnabled(Reviews.PITCHFORK))
        assertTrue(fresh.reviewEnabled(Reviews.ALLMUSIC))
        assertFalse(fresh.reviewEnabled(Reviews.WIKIPEDIA_ARTIST))
        assertFalse(fresh.reviewEnabled(Reviews.ALLMUSIC_ARTIST))
    }

    @Test
    fun `switching one off leaves the others exactly as they were`() {
        // The first change writes the defaults down, or this would switch off all the rest.
        val after = Settings().withReview(Reviews.PITCHFORK, false)
        assertFalse(after.reviewEnabled(Reviews.PITCHFORK))
        assertTrue(after.reviewEnabled(Reviews.WIKIPEDIA))
        assertTrue(after.reviewEnabled(Reviews.ALLMUSIC))
        assertFalse(after.reviewEnabled(Reviews.WIKIPEDIA_ARTIST))
    }

    @Test
    fun `turning an artist source on does not disturb the record's`() {
        val after = Settings().withReview(Reviews.WIKIPEDIA_ARTIST, true)
        assertTrue(after.reviewEnabled(Reviews.WIKIPEDIA_ARTIST))
        assertTrue(after.reviewEnabled(Reviews.WIKIPEDIA))
        assertTrue(after.reviewEnabled(Reviews.PITCHFORK))
    }

    // ------------------------------------------------------------- on disk

    @Test
    fun `a file with no review key at all still means the defaults`() {
        // No key is not an empty set: nobody has chosen anything yet.
        val file = File(temp.root, "settings.json")
        file.writeText("""{"enabledZones":["roon:1"],"enabledServices":[]}""")
        val read = FileSettingsStore(file).read()
        assertNull(read.enabledReviews)
        assertTrue(read.reviewEnabled(Reviews.WIKIPEDIA))
        assertFalse(read.reviewEnabled(Reviews.ALLMUSIC_ARTIST))
    }

    @Test
    fun `an explicitly empty set means nothing, not the defaults`() {
        val file = File(temp.root, "settings.json")
        FileSettingsStore(file).write(Settings(enabledReviews = emptySet()))
        val read = FileSettingsStore(file).read()
        assertEquals(emptySet<String>(), read.enabledReviews)
        assertFalse(read.reviewEnabled(Reviews.WIKIPEDIA))
    }

    @Test
    fun `a choice survives a restart`() {
        val file = File(temp.root, "settings.json")
        FileSettingsStore(file).write(
            Settings().withReview(Reviews.PITCHFORK, false)
                .withReview(Reviews.ALLMUSIC_ARTIST, true)
        )
        val read = FileSettingsStore(file).read()
        assertFalse(read.reviewEnabled(Reviews.PITCHFORK))
        assertTrue(read.reviewEnabled(Reviews.ALLMUSIC_ARTIST))
        assertTrue(read.reviewEnabled(Reviews.WIKIPEDIA))
    }

    // ---------------------------------------------------------- the links

    @Test
    fun `AllMusic links are built through the one encoding rule`() {
        // The query is part of the path here, where a plus is a plus and not a space.
        val url = Reviews.albumUrl("Slint", "Spiderland")!!
        assertTrue(url, url.startsWith("https://www.allmusic.com/search/albums/"))
        assertTrue(url, url.contains("%20"))
        assertFalse("a plus would be searched for literally: $url", url.contains("+"))

        val slashed = Reviews.albumUrl("AC/DC", "Back in Black")!!
        assertFalse("an encoded slash is decoded back into a path segment", slashed.contains("%2F"))

        val artist = Reviews.artistUrl("Cocteau Twins")!!
        assertTrue(artist, artist.startsWith("https://www.allmusic.com/search/artists/"))
    }

    @Test
    fun `nothing worth searching for produces no link`() {
        assertNull(Reviews.albumUrl(null, ""))
        assertNull(Reviews.artistUrl(null))
        assertNull(Reviews.artistUrl("   "))
    }

    @Test
    fun `every source the settings screen offers is one the app knows`() {
        // An unknown id in the stored set could never be drawn or switched off again.
        assertEquals(Reviews.ALL.map { it.id }.toSet(), Reviews.IDS)
        assertEquals(Reviews.ALL.size, Reviews.IDS.size)
    }

    @Test
    fun `the caches are untouched by any of this`() {
        val dir = File(temp.root, "cache")
        FileCacheStore(dir).apply { put("extras", "k", "v"); flush() }
        assertEquals("v", FileCacheStore(dir).load("extras")["k"])
    }
}
