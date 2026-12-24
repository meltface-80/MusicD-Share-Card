package com.musicd.sharecard

import com.musicd.sharecard.spotify.AddWhen
import com.musicd.sharecard.spotify.FileSpotifyStore
import com.musicd.sharecard.spotify.LinedUp
import com.musicd.sharecard.spotify.Record
import com.musicd.sharecard.spotify.SpotifyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** What is kept about Spotify, and that it stays on the phone. */
class SpotifyStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `everything survives a restart`() {
        val file = File(temp.root, "spotify.json")
        val state = SpotifyState(
            "client", "token", "user-library-read", AddWhen.LAST_SONG, LinedUp(listOf("a", "b"), queued = true, at = 5),
            listOf(Record("Goo", "Sonic Youth", listOf("c"), askedAt = 7))
        )
        FileSpotifyStore(file).change { state }
        assertEquals(state, FileSpotifyStore(file).read())
    }

    @Test
    fun `a file that cannot be read costs the sign-in and nothing else`() {
        val file = File(temp.root, "spotify.json")
        for (text in listOf("", "[]", """{"linedUp":"x","waiting":[3],"addWhen":"never"}""")) {
            file.writeText(text)
            assertEquals(text, SpotifyState(), FileSpotifyStore(file).read())
        }
    }

    @Test
    fun `a file that cannot be written still holds until the app is closed`() {
        val blocked = File(temp.root, "a-file").apply { writeText("x") }
        val store = FileSpotifyStore(File(blocked, "spotify.json"))
        store.change { it.copy(refreshToken = "token") }
        assertEquals("token", store.read().refreshToken)
    }

    @Test
    fun `the sign-in is in no backup and moves to no other phone`() {
        assertTrue(SourceText.shell().contains("\"spotify.json\""))
        val excluded = "<exclude domain=\"file\" path=\"spotify.json\" />"
        val old = SourceText.read("app/src/main/res/xml/backup_rules.xml")
        val new = SourceText.read("app/src/main/res/xml/data_extraction_rules.xml")
        assertEquals(1, old.split(excluded).size - 1)
        assertEquals("for a backup and for a move", 2, new.split(excluded).size - 1)
    }
}
