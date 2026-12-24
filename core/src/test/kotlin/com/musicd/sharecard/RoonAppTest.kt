package com.musicd.sharecard

import com.musicd.sharecard.roon.RoonApp
import org.junit.Assert.assertEquals
import org.junit.Test

/** Opening Roon, which has no link to an album: which app goes first, and what is copied. */
class RoonAppTest {

    @Test
    fun `at home it is Roon and away from home it is ARC`() {
        assertEquals(RoonApp.REMOTE, RoonApp.order(coreHere = true).first())
        assertEquals(RoonApp.ARC, RoonApp.order(coreHere = false).first())
        // Both are tried either way, because a household may have only one of them.
        for (here in listOf(true, false)) {
            assertEquals(RoonApp.PACKAGES.toSet(), RoonApp.order(here).toSet())
        }
    }

    @Test
    fun `what is copied is what a library would call the record`() {
        assertEquals(
            "The Offspring Ignition",
            RoonApp.searchText("The Offspring", "Ignition (2008 Remaster)")
        )
        assertEquals(
            "Bruce Springsteen Western Stars",
            RoonApp.searchText("Bruce Springsteen / Scott Tibbs", "Western Stars")
        )
    }
}
