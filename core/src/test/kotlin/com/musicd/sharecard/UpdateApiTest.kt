package com.musicd.sharecard

import com.musicd.sharecard.meta.Updater
import com.musicd.sharecard.meta.metadataHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** Who may look for an update, who may install one, and by which method. */
class UpdateApiTest {

    /** An updater whose manifest address refuses the connection at once. */
    private fun apiWithUpdater() = cardApi(
        updater = Updater(
            http = metadataHttpClient(),
            currentVersion = "1.0.0",
            manifestUrl = "https://127.0.0.1:1/latest.json",
            downloadDir = Files.createTempDirectory("api-update").toFile(),
            install = { throw AssertionError("no install in an API test") }
        )
    )

    @Test
    fun `a host that cannot install an APK says so instead of erroring`() {
        // The page reads "available: false" as nothing to offer.
        val body = cardApi().get("/api/update/status").json
        assertFalse(body.getBoolean("available"))
        assertFalse(body.getBoolean("supported"))
    }

    /** The APK installs on this device, so only its own page offers one. */
    @Test
    fun `only the device itself is told an update is its to install`() {
        val api = apiWithUpdater()
        assertTrue(api.get("/api/update/status", from = ON_DEVICE).json.getBoolean("onDevice"))
        assertFalse(api.get("/api/update/status", from = ON_LAN).json.getBoolean("onDevice"))
    }

    /**
     * The page draws whichever of the three it asked last, so each has to be whole. A
     * check that left out `onDevice` hid the button on the one phone that could update.
     */
    @Test
    fun `every answer about an update has all that the page draws it from`() {
        val declared = SourceText.page().substringAfter("@typedef {object} UpdateState").substringBefore("*/")
        val drawn = Regex("""@property \{.*\} (\w+)""").findAll(declared).map { it.groupValues[1] }.toList()
        assertTrue("$drawn", drawn.size >= 6)
        val api = apiWithUpdater()
        for (answer in listOf(
            api.get("/api/update/status", from = ON_DEVICE),
            api.post("/api/update/check", from = ON_DEVICE),
            api.post("/api/update/apply", from = ON_DEVICE)
        )) {
            assertEquals(emptyList<String>(), drawn.filterNot { answer.json.has(it) })
            assertTrue(answer.json.getBoolean("onDevice"))
        }
    }

    @Test
    fun `installing an update needs the PIN from anywhere but the device`() {
        val api = apiWithUpdater()
        assertEquals(401, api.post("/api/update/check", from = ON_LAN).status)
        assertEquals(401, api.post("/api/update/apply", from = ON_LAN).status)
        assertEquals(200, api.post("/api/update/check", from = ON_DEVICE).status)
    }

    @Test
    fun `an update is never started by a GET`() {
        // A browser can send a GET by itself, as a prefetch, and the device's
        // own browser is trusted without a PIN.
        val api = apiWithUpdater()
        for (path in listOf("/api/update/check", "/api/update/apply")) {
            assertEquals("$path must refuse a GET", 405, api.get(path, from = ON_DEVICE).status)
        }
    }
}
