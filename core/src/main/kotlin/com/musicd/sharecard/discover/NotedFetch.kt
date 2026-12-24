package com.musicd.sharecard.discover

import okhttp3.OkHttpClient
import okhttp3.Request

/** A plain GET whose failures go to the diagnostics instead of being thrown. */
internal class NotedFetch(
    private val http: OkHttpClient,
    private val userAgent: String,
    /** For the tests: anything but null is taken as the answer, with no request. */
    private val stub: (String) -> String?,
    private val note: (String) -> Unit
) {

    fun text(url: String): String? {
        stub(url)?.let { return it }
        val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
        return try {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    note("$url -> HTTP ${response.code}")
                    null
                } else {
                    response.body?.string()
                }
            }
        } catch (e: Throwable) {
            note("$url -> no answer (${e.javaClass.simpleName})")
            null
        }
    }
}
