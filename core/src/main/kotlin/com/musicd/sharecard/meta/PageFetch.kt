package com.musicd.sharecard.meta

import com.musicd.sharecard.Log
import okhttp3.OkHttpClient
import okhttp3.Request

/** A web page as a browser would be served it, or null, with why in the app's log. */
internal fun fetchPage(http: OkHttpClient, userAgent: String, url: String, tag: String): String? {
    val request = Request.Builder()
        .url(url)
        .header("User-Agent", userAgent)
        .header("Accept-Language", "en-US,en;q=0.9")
        .build()
    return try {
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.d(tag, "$url -> ${response.code}")
                null
            } else {
                response.body?.string()
            }
        }
    } catch (e: Exception) {
        Log.d(tag, "$url failed: ${e.message}")
        null
    }
}
