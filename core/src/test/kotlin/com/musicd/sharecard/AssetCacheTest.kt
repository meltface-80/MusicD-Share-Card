package com.musicd.sharecard

import com.musicd.sharecard.api.Assets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A browser may keep the page's files but must ask before every use. The page
 * is versioned by the APK rather than by its URL, so a copy used unasked would
 * run the last version's script against this one's api. An unchanged file costs
 * a 304 with no body.
 */
class AssetCacheTest {

    private val bundle = mapOf(
        "index.html" to "<!doctype html><title>x</title>".toByteArray(),
        "app.js" to "console.log(1)".toByteArray(),
        "style.css" to "body{color:red}".toByteArray()
    )

    private fun apiFor(files: Map<String, ByteArray>) = cardApi(assets = Assets { files[it] })

    private fun api() = apiFor(bundle)

    private fun fetch(path: String, ifNoneMatch: String? = null) = api().send(
        "GET", path,
        headers = if (ifNoneMatch == null) emptyMap() else mapOf("if-none-match" to ifNoneMatch)
    )

    @Test
    fun `an asset may be kept, and must always be revalidated`() {
        val response = fetch("/app.js")
        assertEquals(200, response.status)
        assertEquals("no-cache", response.headers["Cache-Control"])
        assertTrue("an ETag is what makes revalidation cheap", !response.headers["ETag"].isNullOrEmpty())
    }

    @Test
    fun `no-store is gone, and that is the whole change`() {
        // `no-store` keeps nothing, where `no-cache` keeps it and always asks.
        for (path in listOf("/", "/app.js", "/style.css")) {
            assertNotEquals(
                "$path must not forbid storing outright",
                "no-store",
                fetch(path).headers["Cache-Control"]
            )
        }
    }

    @Test
    fun `an unchanged asset answers 304 with no body at all`() {
        val first = fetch("/app.js")
        val tag = first.headers["ETag"]!!
        val again = fetch("/app.js", tag)
        assertEquals(304, again.status)
        assertEquals("a 304 carrying a body is not saving anything", 0, again.body.size)
        assertEquals(tag, again.headers["ETag"])
    }

    @Test
    fun `a stale tag gets the file, which is the update guarantee`() {
        val response = fetch("/app.js", "\"something-older\"")
        assertEquals(200, response.status)
        assertEquals("console.log(1)", String(response.body))
    }

    @Test
    fun `different assets never share a tag`() {
        assertNotEquals(fetch("/app.js").headers["ETag"], fetch("/style.css").headers["ETag"])
    }

    @Test
    fun `the tag follows the bytes, so a new build invalidates it`() {
        val before = fetch("/app.js").headers["ETag"]
        val changed = apiFor(mapOf("app.js" to "console.log(2)".toByteArray())).get("/app.js")
        assertNotEquals("one byte different must mean a different tag", before, changed.headers["ETag"])
    }

    @Test
    fun `a path that escapes the bundle is still refused`() {
        assertEquals(404, fetch("/../secret").status)
        assertEquals(404, fetch("/nope.js").status)
    }
}
