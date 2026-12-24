package com.musicd.sharecard

import com.musicd.sharecard.meta.Updater
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** A version is offered as soon as it is published. GitHub keeps a file asked for by its branch for a while. */
class UpdateFreshTest {

    private val commit = "5203835d46bbb7a5374d318e4d8d6ece57039ab0"
    private var newest = MockResponse().setBody(commit)
    private val asked = ArrayList<String>()

    private val github: MockWebServer = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += request.path + " " + request.getHeader("Accept")
                return when {
                    request.path == "/commits/main" -> newest
                    request.path == "/o/r/main/dist/latest.json" -> manifest("1.0.36")
                    request.path == "/o/r/$commit/dist/latest.json" -> manifest("1.0.37")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        start()
    }

    private fun manifest(version: String): MockResponse = MockResponse()
        .setBody("""{"version": "$version", "url": "https://${github.hostName}/app.apk", "signed": true}""")

    private fun published(): String = Updater(
        OkHttpClient(), "1.0.36", github.url("/o/r/main/dist/latest.json").toString(),
        Files.createTempDirectory("update-fresh").toFile(), { }, github.url("/commits/main").toString()
    ).check().getString("latest")

    @After
    fun stop() = github.shutdown()

    @Test
    fun `the manifest is read as it is in the newest commit, not as the branch was`() {
        assertEquals("1.0.37", published())
        assertTrue("$asked", asked.first().endsWith("application/vnd.github.sha"))
    }

    @Test
    fun `where the newest commit cannot be had, the branch is still read`() {
        val refusals = listOf(
            MockResponse().setResponseCode(403).setBody("API rate limit exceeded"),
            MockResponse().setBody("{\"sha\": \"$commit\"}"), MockResponse().setBody("a".repeat(40))
        )
        for (refusal in refusals) {
            newest = refusal
            assertEquals("1.0.36", published())
        }
    }

    @Test
    fun `the app asks about the branch its manifest is on`() {
        assertTrue(ShareCardApp.UPDATE_MANIFEST_URL.contains("/main/"))
        assertTrue(ShareCardApp.NEWEST_COMMIT_URL.endsWith("/commits/main"))
    }
}
