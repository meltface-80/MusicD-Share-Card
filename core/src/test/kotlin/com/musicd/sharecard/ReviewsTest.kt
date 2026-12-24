package com.musicd.sharecard

import com.musicd.sharecard.settings.FileSettingsStore
import com.musicd.sharecard.settings.Settings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Whether the words about an album are wanted. They are to begin with, unlike rooms and
 * streaming services, because the card has always drawn them.
 */
class ReviewsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val file by lazy { File(temp.root, "settings.json") }

    private fun read(text: String): Settings {
        file.writeText(text)
        return FileSettingsStore(file).read()
    }

    @Test
    fun `they are on until somebody switches them off`() {
        assertTrue(Settings().albumReviews)
        // No key is not an empty list: nobody has chosen anything yet.
        assertTrue(read("""{"enabledZones":["roon:1"],"enabledServices":[]}""").albumReviews)
        assertTrue(read("""{"enabledReviews":null}""").albumReviews)
    }

    @Test
    fun `what was chosen when there were several still holds`() {
        assertFalse("all of them were off", read("""{"enabledReviews":[]}""").albumReviews)
        assertFalse(read("""{"enabledReviews":["pitchfork","allmusic"]}""").albumReviews)
        assertTrue(read("""{"enabledReviews":["wikipedia","pitchfork"]}""").albumReviews)
    }

    @Test
    fun `the choice survives a restart`() {
        for (wanted in listOf(false, true)) {
            FileSettingsStore(file).write(Settings(albumReviews = wanted))
            assertTrue(FileSettingsStore(file).read().albumReviews == wanted)
        }
    }
}
