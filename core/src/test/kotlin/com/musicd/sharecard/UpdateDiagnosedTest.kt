package com.musicd.sharecard

import com.musicd.sharecard.meta.Updater
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * WHY THE UPDATE BUTTON DID NOTHING, SOMEWHERE IT CAN BE READ.
 *
 * Reported as exactly that, and `/api/debug` had NOTHING to say about updates:
 * no section, no line. The reasons exist: a failure sets the error phase and the
 * bar draws it, but only while the update is still offered and that page is
 * still open.
 *
 * THE DIRECTORY IS THE LINE WORTH HAVING. Every other write in this app is
 * survivable, so when one is refused the card, the page and discovery all work
 * and the one route that must WRITE fails with "Permission denied". Nothing on
 * the screen connected those two facts.
 */
class UpdateDiagnosedTest {

    private fun updater(dir: File, version: String = "1.0.20") = Updater(
        OkHttpClient(),
        version,
        "https://example.invalid/latest.json",
        dir,
        { }
    )

    /**
     * THE BRANCH THAT MATTERS MOST, AND IT CANNOT BE REACHED BY CHMOD. These
     * tests run as root here and as somebody else in CI, and root's canWrite
     * is true whatever the mode says — so the probe is injected rather than
     * the directory being made read-only, which would pass for the wrong
     * reason on one machine and fail on the other.
     */
    @Test
    fun `a directory the app cannot write is named, with what it costs`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "sharecard-diag-refused")
        val lines = updater(dir).diagnostics { false }

        val said = lines.joinToString("\n")
        assertTrue(said, lines.any { it.contains("NOT WRITABLE") })
        // The path itself: this line is read off a screen in another room.
        assertTrue(said, lines.any { it.contains(dir.parentFile.path) })
        assertTrue(said, lines.any { it.contains("an update cannot be downloaded") })
    }

    @Test
    fun `a writable directory says so and reports no fault`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "sharecard-diag-ok")
        val said = updater(dir).diagnostics { true }.joinToString("\n")

        assertTrue(said, said.contains("looks writable"))
        assertTrue(said, !said.contains("NOT WRITABLE"))
    }

    /**
     * The version is the first thing any bug report needs and the reason the
     * settings menu grew a version line. A report about updates that does not
     * say what is running says nothing.
     */
    @Test
    fun `the running version is always named`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "sharecard-diag-ver")
        val said = updater(dir, "1.0.26").diagnostics { true }.joinToString("\n")

        assertTrue(said, said.contains("running 1.0.26"))
        // Nothing has been checked for on a freshly started host, and that is
        // a different statement from "you are up to date".
        assertTrue(said, said.contains("nothing checked for yet"))
    }
}
