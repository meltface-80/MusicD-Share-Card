package com.musicd.sharecard.meta

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

/** The host could not be asked, as opposed to having nothing to say. */
internal open class NoAnswer(why: String, cause: Throwable? = null) : IOException(why, cause)

/** It said it was busy, or was too slow about it, which is worth asking again. */
internal class Busy(why: String, cause: Throwable? = null) : NoAnswer(why, cause)

/** One outside service that answers in JSON, asked no faster than it allows. */
internal class JsonHost(
    http: OkHttpClient,
    private val userAgent: String,
    private val base: String,
    intervalMs: Long,
    /** For a host that is often busy. Without it a question is asked once. */
    private val again: Again? = null,
    private val note: (String) -> Unit
) {

    /** Up to [tries] times and until [withinMs] have passed, each cut short after [eachMs]. */
    class Again(val tries: Int, val withinMs: Long, val eachMs: Long)

    private val http =
        if (again == null) http else http.newBuilder().callTimeout(again.eachMs, TimeUnit.MILLISECONDS).build()

    private val gate = RateGate(intervalMs)

    /** Null when the host answered and there is nothing there. Throws [NoAnswer]. */
    fun get(path: String): JSONObject? {
        val until = System.currentTimeMillis() + (again?.withinMs ?: 0)
        var tries = again?.tries ?: 1
        while (true) {
            tries--
            try {
                return gate.start { fetch(path) }
            } catch (e: Busy) {
                val more = tries > 0 && System.currentTimeMillis() < until
                note(if (more) "busy (${e.message}), asking again" else "no answer (${e.message})")
                if (!more) throw e
            } catch (e: NoAnswer) {
                note("no answer (${e.message})")
                throw e
            }
        }
    }

    private fun fetch(path: String): JSONObject? {
        val request = Request.Builder()
            .url(base + path)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .build()
        try {
            http.newCall(request).execute().use { response ->
                if (response.code == TOO_MANY || response.code >= SERVER_FAULT) {
                    throw Busy("HTTP ${response.code}" + response.header(WHOSE_LIMIT)?.let { ", $it" }.orEmpty())
                }
                if (!response.isSuccessful) return null
                return response.body?.string()?.takeIf { it.isNotEmpty() }?.let { JSONObject(it) }
            }
        } catch (e: InterruptedIOException) {
            throw Busy("too slow, ${e.message}", e)
        } catch (e: Exception) {
            throw e as? NoAnswer ?: NoAnswer(e.message.orEmpty())
        }
    }

    private companion object {
        /** MusicBrainz says here which of its limits was reached: this app's own, or everybody's. */
        const val WHOSE_LIMIT = "X-RateLimit-Zone"
        const val TOO_MANY = 429
        const val SERVER_FAULT = 500
    }
}

/** For a path or a query: a space is %20, because in a path "+" is a plus. */
internal fun urlEncode(s: String): String =
    java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
