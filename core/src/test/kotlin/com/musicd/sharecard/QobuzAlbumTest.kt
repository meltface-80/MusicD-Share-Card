package com.musicd.sharecard

import com.musicd.sharecard.meta.QobuzAlbum
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Finding a record's id in Qobuz's own search results, and what is made of that id.
 *
 * The links, slugs and ids are real ones. Qobuz lists every hit twice, once on the art
 * and once on the title, and "Mezzanine" really does bring up the remixes as well.
 */
class QobuzAlbumTest {

    private val qobuz = QobuzAlbum(OkHttpClient(), "test")

    private fun results(vararg slugAndId: Pair<String, String>): String =
        slugAndId.joinToString("") { (slug, id) ->
            """<div class="ReleaseCard"><a href="/us-en/album/$slug/$id">""" +
                """<img src="x"></a><a href="/us-en/album/$slug/$id">t</a></div>"""
        }

    @Test
    fun `the exact album and artist slug is the one taken`() {
        val html = results(
            "mezzanine-massive-attack" to "0724384559953",
            "mezzanine-the-remixes-massive-attack" to "0094635428353"
        )
        assertEquals("0724384559953", qobuz.pick(html, "us-en", "Massive Attack", "Mezzanine"))
    }

    @Test
    fun `an exact match beats a near one that came first`() {
        val html = results(
            "mezzanine-the-remixes-massive-attack" to "0094635428353",
            "mezzanine-massive-attack" to "0724384559953"
        )
        assertEquals("0724384559953", qobuz.pick(html, "us-en", "Massive Attack", "Mezzanine"))
    }

    @Test
    fun `an apostrophe and an abbreviation both match`() {
        val html = results("blowin-up-kiwi-jr" to "xx4tt0fxk187e")
        assertEquals("xx4tt0fxk187e", qobuz.pick(html, "us-en", "Kiwi Jr.", "Blowin' Up"))
    }

    // Qobuz drops the stops in "m.A.A.d" and makes a gap of the slash in "AC/DC".
    @Test
    fun `Qobuz's own punctuation rules do not agree with each other`() {
        assertEquals(
            "tmtynwrp5xr7b",
            qobuz.pick(
                results("good-kid-maad-city-kendrick-lamar" to "tmtynwrp5xr7b"),
                "us-en", "Kendrick Lamar", "good kid, m.A.A.d city"
            )
        )
        assertEquals(
            "0886444889841",
            qobuz.pick(
                results("back-in-black-ac-dc" to "0886444889841"),
                "us-en", "AC/DC", "Back in Black"
            )
        )
    }

    @Test
    fun `an accent does not stop a match`() {
        assertEquals("abc123", qobuz.pick(results("post-bjork" to "abc123"), "us-en", "Björk", "Post"))
    }

    @Test
    fun `a remaster of the right record is still the right record`() {
        val html = results("kid-a-remastered-radiohead" to "0634904078263")
        assertEquals("0634904078263", qobuz.pick(html, "us-en", "Radiohead", "Kid A"))
    }

    // Qobuz answers a query it cannot place with its nearest guess, not with nothing.
    @Test
    fun `a nearest guess is not a match`() {
        val html = results("the-non-existent-first-album-the-urinals" to "jhfliwagsry1p")
        assertNull(qobuz.pick(html, "us-en", "Zzzz", "Nonexistent Album Xyzzy"))
    }

    @Test
    fun `the right title by the wrong artist is not a match`() {
        assertNull(qobuz.pick(results("mezzanine-someone-else" to "999"), "us-en", "Massive Attack", "Mezzanine"))
    }

    @Test
    fun `another storefront's link is ignored`() {
        val html = results("mezzanine-massive-attack" to "0724384559953")
        assertNull(qobuz.pick(html, "gb-en", "Massive Attack", "Mezzanine"))
    }

    @Test
    fun `nothing to match gives no id`() {
        assertNull(qobuz.pick("", "us-en", "Massive Attack", "Mezzanine"))
        assertNull(qobuz.pick(results("x-y" to "1"), "us-en", "Massive Attack", "  "))
    }

    // This is the host the Qobuz app claims; www.qobuz.com is the download store.
    @Test
    fun `the deep link points at the host the app claims`() {
        assertEquals("https://open.qobuz.com/album/", QobuzAlbum.OPEN)
    }

    // ------------------------------------------------- the app's own scheme

    @Test
    fun `an album link also has the app's own scheme`() {
        assertEquals(
            "qobuzapp://album/0724384559953",
            QobuzAlbum.appUri("https://open.qobuz.com/album/0724384559953")
        )
        assertEquals(
            "qobuzapp://album/xx4tt0fxk187e",
            QobuzAlbum.appUri("https://open.qobuz.com/album/xx4tt0fxk187e")
        )
    }

    // The result is handed to startActivity, so it may only be made from an album id.
    @Test
    fun `nothing but our own album link gets turned into an intent`() {
        for (bad in listOf(
            null,
            "",
            "https://open.qobuz.com/album/",
            "https://open.qobuz.com/artist/36819",
            "https://open.qobuz.com/album/123/extra",
            "https://open.qobuz.com/album/123?x=1",
            "https://open.qobuz.com/album/123#Intent;package=com.example;end",
            "https://evil.example/album/123",
            "https://open.qobuz.com.evil.example/album/123",
            "http://open.qobuz.com/album/123",
            "https://www.qobuz.com/us-en/album/mezzanine-massive-attack/0724384559953",
            "https://tidal.com/search?q=x"
        )) {
            assertNull("\"$bad\" must not become an app link", QobuzAlbum.appUri(bad))
        }
    }

    // Without the app named, Android opens it on its Home screen and drops the album.
    @Test
    fun `the app the scheme is meant for is named`() {
        assertEquals("com.qobuz.music", QobuzAlbum.APP_PACKAGE)
    }
}
