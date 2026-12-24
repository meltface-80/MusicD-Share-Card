package com.musicd.sharecard

import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.Pitchfork
import com.musicd.sharecard.meta.PitchforkPage
import com.musicd.sharecard.meta.metadataHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.util.concurrent.CopyOnWriteArrayList

/** Pages in the shapes Pitchfork writes them, and a server that answers with them. */
internal object PitchforkFixtures {

    const val INDEX = "/reviews/albums/"
    const val FEED = "/feed/feed-album-reviews/rss"

    /** A review page with the rating as a bare number, the older of the two shapes. */
    fun page(rating: String, extra: String = "") =
        """<html><head><script type="application/ld+json">
           {"@type":"Review","ratingValue":$rating}
           </script></head><body>$extra</body></html>"""

    /** A review page with the rating as an object that has the score and the flags. */
    fun modernPage(score: String, bnm: Boolean = false, extra: String = "") =
        """<html><body>$extra<script>window.__PRELOADED_STATE__ = {"items":[{
           "contentType":"review","url":"/reviews/albums/x/",
           "ratingValue":{"score":"$score","isBestNewMusic":$bnm,"isBestNewReissue":false}
           }]}</script></body></html>"""

    /** The page of recent reviews, holding [reviews] made with [indexed]. */
    fun indexPage(vararg reviews: String) = """
        <html><body><script>
        window.__PRELOADED_STATE__ = {"transformed":{"bundle":{"containers":[
          {"items":[${reviews.joinToString(",")}]}
        ]}}};
        </script></body></html>
    """.trimIndent()

    fun indexed(
        album: String, artist: String, slug: String, score: String, bnm: Boolean = false
    ) = """{"contentType":"review","url":"/reviews/albums/$slug/",
        "dangerousHed":"<em>$album</em>","subHed":{"name":"$artist"},
        "ratingValue":{"score":"$score","isBestNewMusic":$bnm,"isBestNewReissue":false}}"""

    /** An index holding the one record most of these tests ask about. */
    val lorelei = indexPage(
        indexed(
            "The Singer in My Band", "This Is Lorelei",
            "this-is-lorelei-the-singer-in-my-band", "8.0"
        )
    )

    /** The review on a page, or null when the page was refused. */
    fun reviewFromPage(html: String, url: String, title: String, artist: String): Pitchfork.Review? =
        (PitchforkPage.read(html, url, title, artist) as? PitchforkPage.Outcome.Found)?.review

    /** A Pitchfork that serves [pages] by path, answers 404 for the rest and keeps count. */
    class Fake(@Volatile var pages: Map<String, String>) : Dispatcher() {
        val asked = CopyOnWriteArrayList<String>()

        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            asked += path
            val body = pages[path] ?: return MockResponse().setResponseCode(404)
            return MockResponse().setBody(body)
        }
    }

    /** Runs [test] with a [Fake] and the host it answers on. */
    fun <T> withPitchfork(pages: Map<String, String>, test: (Fake, String) -> T): T {
        val fake = Fake(pages)
        val server = MockWebServer()
        server.dispatcher = fake
        server.start()
        return try {
            test(fake, server.url("/").toString().trimEnd('/'))
        } finally {
            server.shutdown()
        }
    }

    fun client(host: String, store: CacheStore = CacheStore.NONE) =
        Pitchfork(metadataHttpClient(), "test", host, store)

    /** A shelf that lives as long as the test, in place of the file. */
    class MemoryStore : CacheStore {
        private val shelves = HashMap<String, MutableMap<String, String>>()
        override fun load(namespace: String) = shelves[namespace].orEmpty().toMap()
        override fun put(namespace: String, key: String, value: String) {
            shelves.getOrPut(namespace) { LinkedHashMap() }[key] = value
        }
        override fun remove(namespace: String, key: String) { shelves[namespace]?.remove(key) }
    }
}
