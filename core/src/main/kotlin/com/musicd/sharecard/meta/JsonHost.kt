package com.musicd.sharecard.meta

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException

/** The host could not be asked, as opposed to having nothing to say. */
internal open class NoAnswer(why: String) : IOException(why)

/** It said it was busy, which is worth asking again. */
internal class Busy(why: String) : NoAnswer(why)

/** One outside service that answers in JSON, asked no faster than it allows. */
internal class JsonHost(
    private val http: OkHttpClient,
    private val userAgent: String,
    private val base: String,
    intervalMs: Long,
    /** How often a busy host is asked before it is given up on. */
    private val tries: Int = 1,
    private val note: (String) -> Unit
) {

    private val gate = RateGate(intervalMs)

    /** Null when the host answered and there is nothing there. Throws [NoAnswer]. */
    fun get(path: String): JSONObject? {
        repeat(tries - 1) {
            try {
                return gate.run { fetch(path) }
            } catch (e: Busy) {
                note("busy (${e.message}), asking again")
            }
        }
        return gate.run { fetch(path) }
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
                    throw Busy("HTTP ${response.code}")
                }
                if (!response.isSuccessful) return null
                return response.body?.string()?.takeIf { it.isNotEmpty() }?.let { JSONObject(it) }
            }
        } catch (e: Exception) {
            note("no answer (${e.message})")
            throw e as? NoAnswer ?: NoAnswer(e.message.orEmpty())
        }
    }

    private companion object {
        const val TOO_MANY = 429
        const val SERVER_FAULT = 500
    }
}

/** For a path or a query: a space is %20, because in a path "+" is a plus. */
internal fun urlEncode(s: String): String =
    java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
