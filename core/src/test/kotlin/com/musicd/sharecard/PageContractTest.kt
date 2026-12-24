package com.musicd.sharecard

import com.musicd.sharecard.meta.Reviews
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the server sends and what the page reads have to be the same things.
 *
 * The page's own tests (test/page) run it against a stand-in for the server, so
 * they cannot notice a field that one side renamed. These read both sources.
 */
class PageContractTest {

    private val page = SourceText.code(SourceText.page())
    private val api = SourceText.code(SourceText.core("api"))

    /** The names put into JSON by [code]. */
    private fun keysIn(code: String): Set<String> =
        Regex("""put(?:OrNull)?\s*\(\s*"([a-zA-Z]+)"""").findAll(code).map { it.groupValues[1] }.toSet()

    private fun assertRead(from: String, name: String, keys: Set<String>) {
        for (key in keys) {
            assertTrue("$from sends \"$key\" and the page never reads $name.$key",
                Regex("""\b$name\.$key\b""").containsMatchIn(page))
        }
    }

    @Test
    fun `every field of a Discover record is read`() {
        val screen = setOf("picks", "more", "notice")
        val keys = keysIn(SourceText.function(api, "newMusicRoute")) - screen
        assertTrue("$keys", keys.size >= 6)
        assertRead("/api/new", "pick", keys)
        assertRead("/api/new", "answer", screen)
    }

    @Test
    fun `every field of a genre is read`() {
        val besides = setOf("genres", "decades")
        assertRead("/api/genres", "g", keysIn(SourceText.function(api, "genresRoute")) - besides)
        for (key in besides) assertTrue("the page never takes $key", page.contains("$key = []"))
    }

    @Test
    fun `every field of a room is read`() {
        val keys = keysIn(SourceText.function(api, "chooserJson")) -
            setOf("choose", "settled", "rooms", "notices", "grant")
        assertTrue("$keys", keys.size >= 5)
        assertRead("the chooser", "(?:room|r)", keys)
        assertTrue("the server decides when to choose", page.contains("playing.choose"))
        assertTrue("and when to stop asking", page.contains("playing.settled"))
    }

    @Test
    fun `everything the diagnostics report is drawn`() {
        val sent = Regex("""report\s*\.\s*put\s*\(\s*"([a-zA-Z]+)"|"([a-zA-Z]+)" to \w+Notes\b""")
        val keys = sent.findAll(api).map { it.groupValues[1] + it.groupValues[2] }.toSet()
        assertTrue("$keys", keys.size >= 15)
        assertRead("/api/debug", "d", keys)
    }

    @Test
    fun `the diagnostics read nothing of a room that is not sent`() {
        val read = Regex("""\bdebugZone\.([a-zA-Z]+)""").findAll(page).map { it.groupValues[1] }.toSet()
        assertTrue("$read", read.size >= 5)
        assertEquals(emptySet<String>(), read - keysIn(api))
    }

    @Test
    fun `every group of settings has a screen`() {
        for (group in listOf("services", "reviews", "zones")) {
            assertTrue("$group is served to nobody", page.contains("settings.$group"))
        }
    }

    @Test
    fun `one function builds every picture's address, by the name the route reads`() {
        assertEquals(setOf("\"/api/art?u="),
            Regex("\"/api/art\\?[a-zA-Z]+=").findAll(api).map { it.value }.toSet())
        assertTrue(api.contains("request.param(\"u\")"))
        assertTrue(SourceText.function(api, "newMusicRoute").contains("it.art?.let(::artLink)"))
    }

    /** The screen is facts, sleeves and links. Somebody's writing is not held, let alone sent. */
    @Test
    fun `not one word of an article reaches the page`() {
        val route = SourceText.function(api, "newMusicRoute")
        for (word in listOf("excerpt", "summary", "description", "body")) {
            assertFalse("/api/new sends a $word", route.contains("\"$word\""))
        }
        assertFalse("the feed's description is read",
            SourceText.code(SourceText.core("discover")).contains("description"))
    }

    /** The row gives a chip a quarter of a phone, and an artist is as long as the speaker says. */
    @Test
    fun `a review chip's name is short and never made from the record`() {
        for (source in Reviews.ALL) {
            assertTrue("${source.chip} is too long", source.chip.length <= 16)
        }
        assertEquals("Wikipedia", Reviews.chip(Reviews.WIKIPEDIA))
        assertEquals("AllMusic", Reviews.chip(Reviews.ALLMUSIC))
        assertEquals("Wikipedia artist", Reviews.chip(Reviews.WIKIPEDIA_ARTIST))
        assertEquals("AllMusic artist", Reviews.chip(Reviews.ALLMUSIC_ARTIST))
        val built = api.lines().filter { it.contains("reading.put(") || it.contains("Reviews.chip(") }
        assertTrue("the scan found no chips", built.isNotEmpty())
        assertEquals(emptyList<String>(), built.filter { it.contains("$") })
    }

    /**
     * Coming back to the app is not a request for another record, and a timer
     * would question the speakers all day.
     */
    @Test
    fun `nothing redraws the card by itself`() {
        for (event in listOf("visibilitychange", "pageshow", "pagehide", "resume", "focus")) {
            assertFalse("the page listens for $event", page.contains("\"$event\""))
        }
        assertFalse(page.contains("document.hidden"))
        assertFalse(Regex("""set(Interval|Timeout)\([^)]*\bload\(""").containsMatchIn(page))
    }

    @Test
    fun `the page never makes up why a record is new`() {
        assertFalse(page.contains("Because you played"))
    }

    @Test
    fun `there is no Share button, and Roon is never said to be searched`() {
        val both = page + SourceText.code(SourceText.shell())
        for (gone in listOf("Share…", "navigator.share", "shareImage", "ACTION_SEND", "Find on Roon")) {
            assertFalse("$gone is back", both.contains(gone))
        }
    }

    /** Android's own menu is not there until it has refused once, and the switch looks disabled. */
    @Test
    fun `the steps say why a menu may be missing`() {
        val steps = SourceText.function(page, "showGrant")
        assertTrue(steps.contains("only after it has refused"))
        assertTrue(steps.contains("greyed out"))
    }
}
