package com.musicd.sharecard

import com.musicd.sharecard.spotify.SpotifyRefused
import com.musicd.sharecard.spotify.SpotifySignIn
import com.musicd.sharecard.spotify.SpotifyState
import com.musicd.sharecard.spotify.SpotifyStore
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

/** Signing in without a secret, and staying signed in for as long as Spotify allows. */
class SpotifySignInTest {

    private val spotify = FakeSpotify()
    private var now = 1_000_000L

    @After
    fun stop() = spotify.stop()

    private fun signIn(store: SpotifyStore) =
        SpotifySignIn(OkHttpClient(), store, { RETURN }, spotify.accounts) { now }

    private val fresh = SpotifyStore.inMemory(SpotifyState(FakeSpotify.CLIENT))

    private fun refuse(error: String, code: Int = 400) {
        spotify.signsIn = { MockResponse().setResponseCode(code).setBody("""{"error":"$error"}""") }
    }

    @Test
    fun `the page it opens is asked for a code, and shown a hash and never the word`() {
        val signIn = signIn(fresh)
        val url = signIn.begin().toHttpUrl()
        assertEquals("/accounts/authorize", url.encodedPath)
        assertEquals("code", url.queryParameter("response_type"))
        assertEquals(FakeSpotify.CLIENT, url.queryParameter("client_id"))
        assertEquals(RETURN, url.queryParameter("redirect_uri"))
        assertEquals("S256", url.queryParameter("code_challenge_method"))
        assertEquals(
            "user-read-playback-state user-modify-playback-state user-library-read playlist-read-private " +
                "user-library-modify user-read-recently-played playlist-read-collaborative",
            url.queryParameter("scope")
        )

        signIn.finish("the-code", url.queryParameter("state")!!)
        val sent = spotify.forms.single()
        val word = sent.getValue("code_verifier")
        assertTrue("$word is ${word.length} long", word.length in 43..128)
        val hash = MessageDigest.getInstance("SHA-256").digest(word.toByteArray())
        assertEquals(
            url.queryParameter("code_challenge"), Base64.getUrlEncoder().withoutPadding().encodeToString(hash)
        )
        assertFalse(url.toString().contains(word))
        assertEquals("authorization_code", sent["grant_type"])
        assertEquals("the-code", sent["code"])
        assertEquals(RETURN, sent["redirect_uri"])
        assertEquals("refresh-2", fresh.read().refreshToken)
        assertTrue(signIn.connected)
    }

    @Test
    fun `each sign-in has a word and a state of its own`() {
        val signIn = signIn(fresh)
        val (first, second) = List(2) { signIn.begin().toHttpUrl() }
        for (name in listOf("state", "code_challenge")) {
            assertNotEquals(first.queryParameter(name), second.queryParameter(name))
        }
    }

    /** Another page can send the browser here with a code for somebody else's account. */
    @Test
    fun `a code nobody here asked for is not taken`() {
        val signIn = signIn(fresh)
        assertThrows(SpotifyRefused::class.java) { signIn.finish("the-code", "") }
        val state = signIn.begin().toHttpUrl().queryParameter("state")!!
        assertThrows(SpotifyRefused::class.java) { signIn.finish("the-code", "another") }
        assertTrue("nothing is to be sent", spotify.forms.isEmpty())
        signIn.finish("the-code", state)
        assertThrows("used twice", SpotifyRefused::class.java) { signIn.finish("the-code", state) }
    }

    @Test
    fun `a token is used until just before it ends, and the new refresh token replaces the old`() {
        val store = FakeSpotify.signedIn()
        val signIn = signIn(store)
        assertEquals("access-1", signIn.token())
        assertEquals("refresh-1", spotify.forms.single()["refresh_token"])
        now += 3_500_000
        signIn.token()
        assertEquals(1, spotify.forms.size)
        now += 50_000
        signIn.token()
        assertEquals("refresh-2", spotify.forms[1]["refresh_token"])
        assertEquals("refresh-2", store.read().refreshToken)
    }

    @Test
    fun `an answer without a refresh token keeps the one there is`() {
        spotify.signsIn = { MockResponse().setBody("""{"access_token":"a","expires_in":3600}""") }
        val store = FakeSpotify.signedIn()
        signIn(store).token()
        assertEquals("refresh-1", store.read().refreshToken)
    }

    @Test
    fun `a dead sign-in is let go, and says to sign in again`() {
        refuse("invalid_grant")
        val store = FakeSpotify.signedIn()
        val refused = assertThrows(SpotifyRefused::class.java) { signIn(store).token() }
        assertTrue(refused.why, refused.why.contains("sign in again"))
        assertEquals("", store.read().refreshToken)
        assertEquals("the Client ID is not typed twice", FakeSpotify.CLIENT, store.read().clientId)
    }

    @Test
    fun `trouble at Spotify's end does not sign anybody out`() {
        for ((error, code) in listOf("invalid_client" to 400, "server_error" to 503, "" to 429)) {
            refuse(error, code)
            val store = FakeSpotify.signedIn()
            assertThrows(SpotifyRefused::class.java) { signIn(store).token() }
            assertEquals(error, "refresh-1", store.read().refreshToken)
        }
        val store = FakeSpotify.signedIn()
        spotify.stop()
        assertThrows(SpotifyRefused::class.java) { signIn(store).token() }
        assertEquals("refresh-1", store.read().refreshToken)
    }

    private companion object {
        const val RETURN = "http://127.0.0.1:8748/spotify"
    }
}
