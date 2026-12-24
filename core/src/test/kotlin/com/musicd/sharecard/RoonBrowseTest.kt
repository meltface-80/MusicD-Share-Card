package com.musicd.sharecard

import com.musicd.sharecard.roon.RoonBrowse
import com.musicd.sharecard.roon.ZoneRefIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Adding a record to a Roon queue: the parts that need no Core to answer. */
class RoonBrowseTest {

    @Test
    fun `the zone id handed to Roon is Roon's own`() {
        // The source in front of it is this app's, and Roon does not know it.
        assertEquals("1601...", ZoneRefIds.raw("roon:1601..."))
        assertEquals("plain", ZoneRefIds.raw("plain"))
    }

    @Test
    fun `not being connected is an answer, not a crash`() {
        val browse = RoonBrowse { null }
        val outcome = browse.queueAlbum("Spiderland", "Slint", "roon:1")
        assertTrue(outcome.detail, !outcome.queued)
        assertTrue(outcome.detail, outcome.detail.contains("Roon"))
    }
}
