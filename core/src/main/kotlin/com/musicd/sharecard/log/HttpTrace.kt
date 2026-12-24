package com.musicd.sharecard.log

import com.musicd.sharecard.Log
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Writes down every request this app makes: what was asked, the answer and how long it took. */
class HttpTrace(private val tag: String) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        // A speaker's address is the same whatever it is asked. The action is what tells them apart.
        val action = request.header("SOAPACTION")?.substringAfterLast('#')?.trim('"')?.let { " $it" }.orEmpty()
        val asked = "${request.method} ${request.url}$action"
        val started = System.nanoTime()
        fun took() = "${TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)} ms"
        try {
            val response = chain.proceed(request)
            Log.d(tag, "$asked -> ${response.code} in ${took()}")
            return response
        } catch (e: IOException) {
            Log.d(tag, "$asked -> no answer in ${took()}: ${e.message}")
            throw e
        }
    }
}
