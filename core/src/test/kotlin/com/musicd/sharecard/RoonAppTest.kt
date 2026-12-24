package com.musicd.sharecard

import com.musicd.sharecard.roon.RoonApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Opening Roon, which is the most that can be done with it from a link.
 */
class RoonAppTest {

    @Test
    fun `at home it is Roon and away from home it is ARC`() {
        assertEquals(RoonApp.REMOTE, RoonApp.order(coreHere = true).first())
        assertEquals(RoonApp.ARC, RoonApp.order(coreHere = false).first())
        // Both are always tried. A household with only one of them installed
        // should not be told that Roon is missing.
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

    @Test
    fun `the manifest names every package this app asks about`() {
        /*
         * Android 11 answers "not installed" for a package the manifest does
         * not name, so a missing line here is a button that says Roon could
         * not be opened on a phone that has it. Nothing on a JVM can see that.
         */
        val manifest = File("../app/src/main/AndroidManifest.xml")
        assertTrue("cannot find ${manifest.absolutePath}", manifest.isFile)
        val declared = Regex("""<package\s+android:name="([^"]+)"""")
            .findAll(manifest.readText().substringAfter("<queries>").substringBefore("</queries>"))
            .map { it.groupValues[1] }.toSet()
        assertEquals(RoonApp.PACKAGES.toSet(), declared)
    }
}
