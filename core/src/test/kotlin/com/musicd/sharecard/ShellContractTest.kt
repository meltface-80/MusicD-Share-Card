package com.musicd.sharecard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Android half, read rather than run: there is no device here, and each of
 * these fails silently on one.
 */
class ShellContractTest {

    private val page = SourceText.code(SourceText.page())
    private val shell = SourceText.code(SourceText.shell())
    private val manifest = SourceText.read("app/src/main/AndroidManifest.xml")

    @Test
    fun `everything the page asks the app for is something it offers`() {
        val asked = Regex("""\b(?:shell|app)\??\.(?!js\b)(\w+)""").findAll(page).map { it.groupValues[1] }.toSet()
        val offered = Regex("""@JavascriptInterface\s+fun (\w+)""").findAll(shell)
            .map { it.groupValues[1] }.toSet()
        assertTrue("$asked", asked.size >= 5)
        assertEquals("asked for and not offered", emptySet<String>(), asked - offered)
        assertEquals("offered and never asked for", emptySet<String>(), offered - asked)
    }

    /** An address and not the bytes: Android passes read access on to whichever app is pasted into. */
    @Test
    fun `the picture goes on the clipboard as an address another app may read`() {
        val copy = SourceText.function(shell, "copyImage")
        assertTrue(copy.contains("ClipData.newUri("))
        assertTrue(shell.contains("FileProvider.getUriForFile("))
        val provider = manifest.substringAfter("androidx.core.content.FileProvider").substringBefore("</provider>")
        assertTrue(provider.contains("android:grantUriPermissions=\"true\""))
        assertTrue(provider.contains(".shares\""))
    }

    @Test
    fun `the page is told of a return only when it sent somebody away`() {
        val body = SourceText.function(shell, "onWindowFocusChanged")
        val gate = body.indexOf("!settingsOpened) return")
        val spent = body.indexOf("settingsOpened = false")
        val tells = body.indexOf("shareCardReturned")
        assertTrue("every return would look again", gate in 0 until tells)
        assertTrue("one trip to Settings would count for ever", spent in 0 until tells)
        assertTrue(page.contains("shareCardReturned ="))
    }

    @Test
    fun `the page is told of a volume key, and Android still gets it`() {
        val body = SourceText.function(shell, "dispatchKeyEvent")
        assertTrue(body.contains("shareCardTurned"))
        assertEquals("return super.dispatchKeyEvent(event)", Regex("return .*").findAll(body).single().value)
        assertTrue(page.contains("shareCardTurned ="))
    }

    @Test
    fun `the page is loaded once and never reloaded`() {
        assertFalse(shell.contains("onResume"))
        assertFalse(shell.contains(".reload()"))
        assertEquals(1, Regex("""\bloadUrl\(""").findAll(shell).count())
    }

    @Test
    fun `the screen stays upright when the phone is turned`() {
        val window = manifest.substringAfter("android:name=\".MainActivity\"").substringBefore('>')
        assertTrue(window.contains("android:screenOrientation=\"portrait\""))
        assertFalse("the code would turn it after all", shell.contains("requestedOrientation"))
    }

    /** Without a chrome client a file field does nothing, and one left unanswered is dead for good. */
    @Test
    fun `a file field opens a picker and is always answered`() {
        for (part in listOf("webChromeClient = ", "fun onShowFileChooser", "fun onActivityResult")) {
            assertTrue("$part has gone", shell.contains(part))
        }
        assertTrue(SourceText.function(shell, "onActivityResult").contains("chrome.answer("))
        // The window's own, and not the service's.
        val window = shell.substringAfter("class MainActivity")
        assertTrue(SourceText.function(window, "onDestroy").contains("chrome.answer(null)"))
    }

    /** The bar of colour before the page arrives is the page's own. */
    @Test
    fun `the window opens in the page's colour`() {
        val ground = Regex("""--bg:\s*#([0-9a-f]{6})""").find(SourceText.styles())!!.groupValues[1]
        val colors = SourceText.read("app/src/main/res/values/colors.xml").lowercase()
        assertTrue("the page is #$ground", colors.contains("#ff$ground"))
        assertTrue(SourceText.read("app/src/main/assets/web/manifest.json").lowercase().contains("#$ground"))
        assertTrue(SourceText.html().contains("content=\"#$ground\""))
    }
}
