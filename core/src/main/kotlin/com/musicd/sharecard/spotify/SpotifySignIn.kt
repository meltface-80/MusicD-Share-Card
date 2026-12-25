package com.musicd.sharecard.spotify

import com.musicd.sharecard.Log
import com.musicd.sharecard.meta.urlEncode
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Spotify could not do it, said in words for the person who asked. When it [isPassing] it may in a moment. */
internal open class SpotifyRefused(why: String, val isPassing: Boolean = false) : Exception(why) {
    val why: String get() = message.orEmpty()
}

/**
 * Signing in to Spotify, and staying signed in.
 *
 * It is Spotify's way for an app that can keep no secret (PKCE): a random word is made for each
 * sign-in, only its hash is sent along, and the word itself is what the code that comes back is
 * exchanged with. The person's own Client ID is all that has to be typed in.
 */
internal class SpotifySignIn(
    private val http: OkHttpClient,
    private val store: SpotifyStore,
    /** Where Spotify sends the browser back to, on this phone. */
    private val returnTo: () -> String,
    private val accounts: String,
    private val clock: () -> Long = System::currentTimeMillis
) {

    /** One sign-in on its way. In memory only: it is worth nothing after a few minutes. */
    private class Started(val state: String, val verifier: String, val returnTo: String)

    private var started: Started? = null
    private var access = ""
    private var goodUntil = 0L

    val connected: Boolean get() = store.read().refreshToken.isNotEmpty()

    /** The address of Spotify's sign-in page for one attempt. */
    @Synchronized
    fun begin(): String {
        val attempt = Started(random(), random(), returnTo())
        started = attempt
        val hash = MessageDigest.getInstance("SHA-256").digest(attempt.verifier.toByteArray())
        val asked = listOf(
            "client_id" to store.read().clientId, "response_type" to "code",
            "redirect_uri" to attempt.returnTo, "state" to attempt.state, "scope" to SCOPE,
            "code_challenge_method" to "S256", "code_challenge" to encoded(hash)
        )
        return "$accounts/authorize?" + asked.joinToString("&") { (name, value) -> "$name=${urlEncode(value)}" }
    }

    /** Takes the code Spotify sent the browser back with. Only for the attempt that was started here. */
    @Synchronized
    fun finish(code: String, state: String) {
        val attempt = started?.takeIf { it.state == state }
            ?: throw SpotifyRefused("That sign-in was not started here, or is an old one. Press Connect again.")
        started = null
        val answer = ask(
            "grant_type" to "authorization_code", "code" to code, "redirect_uri" to attempt.returnTo,
            "code_verifier" to attempt.verifier
        )
        if (answer.strOrNull("refresh_token") == null) throw SpotifyRefused("Spotify did not finish the sign-in.")
        // Left out of the answer when all of it was allowed.
        store.change { it.copy(scope = SCOPE) }
        keep(answer)
        Log.i(TAG, "connected")
    }

    /** Whether the person has allowed this. Refreshing a sign-in never adds to what was allowed with it. */
    fun allows(scope: String): Boolean = scope in store.read().scope.split(' ')

    /** A token for one request. [fresh] asks for another when the last was refused. */
    @Synchronized
    fun token(fresh: Boolean = false): String {
        if (!fresh && access.isNotEmpty() && clock() < goodUntil) return access
        val refresh = store.read().refreshToken.ifEmpty { throw SpotifyRefused(AGAIN) }
        keep(ask("grant_type" to REFRESH, "refresh_token" to refresh))
        return access
    }

    @Synchronized
    fun disconnect() {
        access = ""
        store.change { it.copy(refreshToken = "", scope = "", linedUp = LinedUp(), waiting = emptyList()) }
    }

    private fun keep(answer: JSONObject) {
        access = answer.strOrNull("access_token") ?: throw SpotifyRefused("Spotify did not answer the sign-in.")
        goodUntil = clock() + (answer.optLong("expires_in") - EARLY_S) * 1000
        // A new one replaces the old, which stops working. None means the old one is still good.
        answer.strOrNull("refresh_token")?.let { next -> store.change { it.copy(refreshToken = next) } }
        answer.strOrNull("scope")?.let { said -> store.change { it.copy(scope = said) } }
    }

    private fun ask(vararg fields: Pair<String, String>): JSONObject {
        val form = FormBody.Builder().add("client_id", store.read().clientId)
        for ((name, value) in fields) form.add(name, value)
        val request = Request.Builder().url("$accounts/api/token").post(form.build()).build()
        try {
            http.newCall(request).execute().use { response ->
                val answer = runCatching { JSONObject(response.body?.string().orEmpty()) }.getOrDefault(JSONObject())
                if (response.isSuccessful) return answer
                throw refusal(response.code, answer.str("error"), fields.first().second == REFRESH)
            }
        } catch (e: IOException) {
            Log.w(TAG, "the sign-in was not answered: ${e.message}")
            throw SpotifyRefused(NO_ANSWER)
        }
    }

    /** Only invalid_grant means the token is dead. After anything else it may still be good, and is kept. */
    private fun refusal(code: Int, error: String, refreshing: Boolean): SpotifyRefused {
        Log.w(TAG, "the sign-in was refused: HTTP $code $error")
        if (error == "invalid_grant" && refreshing) disconnect()
        return when (error) {
            "invalid_grant" -> SpotifyRefused(AGAIN)
            "invalid_client" -> SpotifyRefused("Spotify does not know that Client ID. Check it in Settings → Spotify.")
            else -> SpotifyRefused("Spotify could not sign you in just now (HTTP $code). Try again.")
        }
    }

    /** 43 letters, digits, "-" and "_", which is what Spotify asks for at least. */
    private fun random(): String = encoded(ByteArray(32).also(SecureRandom()::nextBytes))

    private fun encoded(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    companion object {
        private const val TAG = "Spotify"
        private const val REFRESH = "refresh_token"

        /** To see what is playing, to command it, and the person's library. Nothing about the person. */
        val SCOPE = (listOf("user-read-playback-state", "user-modify-playback-state") + SpotifyLibrary.SCOPES)
            .joinToString(" ")

        const val AGAIN = "Spotify needs you to sign in again. Settings → Spotify → Connect."
        const val NO_ANSWER = "Spotify did not answer."

        /** Asked for a minute before the old one ends, so that none ends on its way. */
        private const val EARLY_S = 60
    }
}
