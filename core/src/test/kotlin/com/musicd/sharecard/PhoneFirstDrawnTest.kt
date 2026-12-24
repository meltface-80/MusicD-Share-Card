package com.musicd.sharecard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The page's half of "this phone first", and of Discover's one button.
 *
 * SCANNED, because there is no browser here. The flows themselves were driven
 * in one when they were written; what these hold is the order of two requests
 * and the names either side of the bridge, which are the parts a later edit
 * breaks without anything looking wrong.
 */
class PhoneFirstDrawnTest {

    private fun read(path: String): String {
        val file = File("../$path")
        assertTrue("cannot find ${file.absolutePath}", file.isFile)
        return file.readText()
    }

    /** Comments quote what they are guarding against, so they are not read. */
    private fun codeOnly(text: String): String =
        Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL).replace(text, "")
            .lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")

    private val page by lazy { codeOnly(read("app/src/main/assets/web/app.js")) }
    private val android = "app/src/main/java/com/musicd/sharecard/android"
    private val bridge by lazy { codeOnly(read("$android/ShareBridge.kt")) }
    private val activity by lazy { codeOnly(read("$android/MainActivity.kt")) }

    /** One function out of the page, up to the next at the same indent. */
    private fun function(name: String): String {
        val lines = page.lines()
        val at = lines.indexOfFirst { Regex("^  (async )?function $name\\(").containsMatchIn(it) }
        assertTrue("$name has gone from app.js", at >= 0)
        val end = lines.drop(at + 1).indexOfFirst { it == "  }" }
        return lines.drop(at).take(end + 2).joinToString("\n")
    }

    @Test
    fun `the phone is asked before the rooms are looked for`() {
        // Listing the rooms is a discovery sweep. With it first, music playing
        // on a phone with no Wi-Fi waited for a network to fail to answer.
        val load = function("load")
        val here = load.indexOf("askHere(")
        val rooms = load.indexOf("await loadZones(")
        assertTrue("load() no longer asks this phone first", here >= 0)
        assertTrue("load() no longer waits for the rooms at all", rooms >= 0)
        assertTrue("the discovery sweep runs before this phone is asked", here < rooms)
        assertTrue(function("askHere").contains("here=1"))
    }

    @Test
    fun `being refused is drawn, wherever it is served`() {
        for (field in listOf("here.grant", "playing.grant")) {
            assertTrue("the server sends grant and the page never reads $field", page.contains(field))
        }
        // The line under a card is written in several places, and each of them
        // has to go through the one function that adds the button.
        assertFalse(
            "buildActions writes the hint itself and would wipe the button",
            function("buildActions").contains("hintEl.textContent")
        )
    }

    @Test
    fun `every bridge call the page makes is one the shell answers`() {
        val asked = Regex("""\bshell\.(\w+)""").findAll(page).map { it.groupValues[1] }.toSet()
        assertTrue("the page calls nothing on the shell — has the scan broken?", asked.size >= 3)
        val offered = Regex("""@JavascriptInterface\s+fun (\w+)""")
            .findAll(bridge).map { it.groupValues[1] }.toSet()
        for (name in asked) {
            assertTrue(
                "app.js calls MusicDShare.$name and ShareBridge does not expose it, so " +
                    "the button is never drawn or does nothing",
                name in offered
            )
        }
    }

    @Test
    fun `coming back looks again only when this page sent them away`() {
        // The rule PageRefreshTest holds is that returning to the app is not a
        // request. This is the one exception and it must stay one.
        val body = activity.substringAfter("override fun onWindowFocusChanged")
            .substringBefore("override fun ")
        val gate = body.indexOf("!settingsOpened) return")
        val spent = body.indexOf("settingsOpened = false")
        val tells = body.indexOf("shareCardReturned")
        assertTrue("the page is no longer told", tells >= 0)
        assertTrue("every return to the app would look again", gate in 0 until tells)
        assertTrue("one trip to Settings would count for ever", spent in 0 until tells)

        val handler = page.substringAfter("window.shareCardReturned =").substringBefore("};")
        assertTrue(
            "a card must survive somebody coming back to it",
            handler.contains("""stage.querySelector(".grant")""")
        )
        assertFalse("the steps would be taken down and redrawn", handler.contains("load("))
    }

    @Test
    fun `Discover leads with the app this device chose`() {
        val row = function("drawRecordActions")
        assertTrue("the choice is not consulted", row.contains("discoverApp()"))
        assertTrue("the server's own link is not used", row.contains("extras.preferred"))
        // A URL built here would be a second home for the storefront and
        // encoding rules, which is how the two drift.
        assertFalse(page.contains("open.spotify.com"))
        assertTrue(
            "nobody having chosen must ask, not pick a service for them",
            row.contains("Choose your music app")
        )
        assertTrue(
            "Settings must reach it too",
            page.contains("settings-app")
        )
    }

    @Test
    fun `Roon is opened and never said to be searched`() {
        // It has no link to a record, so the words must not promise one.
        assertFalse(page.contains("Find on Roon"))
        assertTrue(function("drawRecordActions").contains("Open Roon"))
        // And it is offered only where something can open it.
        assertEquals(
            "return !!(shell && shell.openRoon);",
            function("canOpenRoon").lines()[1].trim()
        )
        assertTrue(function("showServicePicker").contains("canOpenRoon()"))
    }
}
