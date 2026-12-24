package com.musicd.sharecard

import com.musicd.sharecard.api.CardApi
import com.musicd.sharecard.meta.QobuzAlbum
import com.musicd.sharecard.meta.ServicesHere
import com.musicd.sharecard.settings.Settings
import com.musicd.sharecard.settings.SettingsStore
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Only the music apps on this phone are offered, and Spotify whether it is there or not. */
class ServicesHereTest {

    private val qobuz = "com.qobuz.music"
    private val tidal = "com.aspiro.tidal"

    private val installed = HashSet<String>()

    private val pagesRead = AtomicInteger()

    /** Qobuz's site, which has nothing. */
    private val qobuzPages = OkHttpClient.Builder().addInterceptor { chain ->
        pagesRead.incrementAndGet()
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(404).message("").body("".toResponseBody()).build()
    }.build()

    /** Every service switched on, so that only what is installed decides. */
    private val api: CardApi = cardApi(
        settings = SettingsStore.inMemory(Settings(enabledServices = setOf("qobuz", "tidal", "spotify"))),
        qobuz = QobuzAlbum(qobuzPages, "test"),
        installed = installed::contains
    )

    private fun ids(all: JSONArray, name: String) = (0 until all.length()).map { all.getJSONObject(it).getString(name) }

    private fun settings() = ids(api.get("/api/settings").json.getJSONArray("services"), "id")

    private val record = mapOf("album" to "Spiderland", "artist" to "Slint", "fast" to "1")

    private fun links(list: String) =
        ids(api.get("/api/extras", record + ("service" to "tidal,qobuz")).json.getJSONArray(list), "service")

    @Test
    fun `a service is offered while its app is on the phone`() {
        assertEquals(listOf("spotify"), settings())
        installed += tidal
        assertEquals("it was installed just now", listOf("tidal", "spotify"), settings())
        installed += qobuz
        assertEquals(listOf("qobuz", "tidal", "spotify"), settings())
        installed -= tidal
        assertEquals(listOf("qobuz", "spotify"), settings())
    }

    @Test
    fun `nothing is linked to an app that is not here, under a card or from Discover`() {
        assertEquals(listOf("spotify"), links("links"))
        assertEquals(emptyList<String>(), links("preferred"))
        installed += qobuz
        assertEquals(listOf("qobuz", "spotify"), links("links"))
        assertEquals(listOf("qobuz"), links("preferred"))
    }

    @Test
    fun `Qobuz's page is not read for a phone without Qobuz`() {
        val picked = record - "fast" + ("picked" to "1")
        assertTrue(api.get("/api/qobuz", picked).json.isNull("url"))
        assertEquals(0, pagesRead.get())
        installed += qobuz
        api.get("/api/qobuz", picked)
        assertEquals(1, pagesRead.get())
    }

    @Test
    fun `the diagnostics say what Android answered`() {
        installed += "com.roon.mobile"
        val notes = ServicesHere(installed::contains).notes()
        assertTrue("$notes", "com.roon.mobile is installed" in notes)
        assertTrue("$notes", "com.qobuz.music is not installed" in notes)
        assertFalse("Spotify is not asked about", notes.any { it.contains("spotify") })
    }

    @Test
    fun `the manifest names every package this app asks about`() {
        // Android answers "not installed" for a package the manifest does not name.
        val manifest = File("../app/src/main/AndroidManifest.xml")
        assertTrue("cannot find ${manifest.absolutePath}", manifest.isFile)
        val declared = Regex("""<package\s+android:name="([^"]+)"""")
            .findAll(manifest.readText().substringAfter("<queries>").substringBefore("</queries>"))
            .map { it.groupValues[1] }.toSet()
        assertEquals(ServicesHere.ASKED.toSet(), declared)
        assertEquals(setOf(qobuz, tidal, "com.roon.mobile", "com.roon.onthego"), declared)
    }
}
