package com.musicd.sharecard

import com.musicd.sharecard.device.CardFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * COPY, NOT SHARE, IN THE APP.
 *
 * This app said for its whole life that a picture cannot be put on Android's
 * clipboard, and drew Share instead. The owner's other apps have been doing it
 * all along: a content:// address to the PNG through the app's own FileProvider,
 * handed over with ClipData.newUri. Android itself lets whichever app is pasted
 * into read that address. What had really failed was the WebView's own clipboard.
 *
 * The clipboard and the paste belong to a device, so the shell half is a source
 * scan. The file's name is the half that can be wrong on its own, and is here.
 */
class CopyCardTest {

    private fun read(path: String) = File("../$path").readText()

    /** Comments out, or the paragraph explaining Share would fail the scan. */
    private fun code(path: String) = read(path)
        .replace(Regex("(?s)/\\*.*?\\*/"), "")
        .lines().filterNot { it.trim().startsWith("//") }.joinToString("\n")

    private val shell = "app/src/main/java/com/musicd/sharecard/android/ShareBridge.kt"
    private val page = "app/src/main/assets/web/app.js"

    @Test
    fun `the picture goes on the clipboard as an address another app may read`() {
        val copy = code(shell).substringAfter("fun copyImage(").substringBefore("@JavascriptInterface")
        assertTrue("not on the clipboard", copy.contains("setPrimaryClip(ClipData.newUri("))
        assertTrue("not through the provider", copy.contains("FileProvider.getUriForFile("))
        // Android passes the permission on only where the provider allows it.
        val provider = read("app/src/main/AndroidManifest.xml")
            .substringAfter("androidx.core.content.FileProvider").substringBefore("</provider>")
        assertTrue(provider.contains("android:grantUriPermissions=\"true\""))
        assertTrue(provider.contains(".shares\""))
    }

    @Test
    fun `there is no Share button and nothing left behind it`() {
        for (path in listOf(page, shell)) {
            val text = code(path)
            for (gone in listOf("Share…", "navigator.share", "shareImage", "ACTION_SEND")) {
                assertFalse("$path still has $gone", text.contains(gone))
            }
        }
    }

    @Test
    fun `the page asks the app to copy, and says so when it could not`() {
        val actions = code(page).substringAfter("function buildActions()").substringBefore("\n  }\n")
        assertTrue(actions.contains("shell.copyImage"))
        assertTrue("a refusal has to reach the screen", actions.contains("Could not copy"))
    }

    /**
     * ANDROID READS THE KIND OF FILE OFF THE END OF ITS NAME. The name was cut
     * to 96 characters from the front, so a long title lost its ".png" and the
     * picture would have been offered to the other app as an unknown file.
     */
    @Test
    fun `a copied card is always a png, however long the record's name`() {
        val long = "Godspeed_You_Black_Emperor-" + "Lift_Your_Skinny_Fists_".repeat(8) + ".png"
        val name = CardFile.name(long)
        assertTrue(name, name.endsWith(".png"))
        assertTrue("${name.length}", name.length <= 96)
        assertEquals("Slint-Spiderland.png", CardFile.name("Slint-Spiderland.png"))
        assertEquals("card.png", CardFile.name(""))
        assertEquals("card.png", CardFile.name(".png"))
    }

    /** The page names the file; it must not be able to choose the folder. */
    @Test
    fun `a name cannot walk out of its folder`() {
        assertEquals("evil.png", CardFile.name("../../files/evil.png"))
        assertEquals("evil.png", CardFile.name("..\\..\\evil.png"))
        assertEquals("card.png", CardFile.name(".."))
        assertFalse(CardFile.name("a b/c:d*e").contains(Regex("[^A-Za-z0-9._-]")))
    }
}
