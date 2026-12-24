package com.musicd.sharecard.api

import com.musicd.sharecard.Log
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.log.DiagnosticsFile
import com.musicd.sharecard.log.EventLog
import com.musicd.sharecard.str
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** The report on how things stand, the file that carries it with the log, and the page's own lines. */
internal class LogRoutes(
    private val diagnostics: Diagnostics,
    events: EventLog?,
    version: String,
    private val access: Access
) {

    private class Made(val at: Long, val report: JSONObject)

    private val file = DiagnosticsFile(events, version)

    @Volatile
    private var last: Made? = null

    fun report(request: Request): Response = Json.obj(fresh())

    private fun fresh(): JSONObject =
        diagnostics.run().also { last = Made(System.nanoTime(), it) }

    /**
     * The text file. It carries what this house has listened to, so another device
     * needs the PIN for it, though nothing is changed.
     *
     * A report made a moment ago, for the screen the button is on, is used again:
     * making one searches the whole network.
     */
    fun save(request: Request): Response = access.guard(request) {
        val recent = last?.takeIf { System.nanoTime() - it.at < RECENT_NS }
        val text = file.build { recent?.report ?: fresh() }
        Log.i(TAG, "diagnostics file made, ${text.size} bytes")
        Response.bytes(200, "text/plain; charset=utf-8", text)
    }

    /** What went wrong on the page, which has no log of its own. */
    fun note(request: Request): Response {
        val body = Json.body(request)
        val text = body.str("text").take(MAX_NOTE)
        if (text.isBlank()) return Json.error(400, "Nothing to write down.")
        if (body.str("level") == "error") Log.w(PAGE, text) else Log.i(PAGE, text)
        return Json.obj(JSONObject().put("ok", true))
    }

    private companion object {
        const val TAG = "Diagnostics"
        const val PAGE = "Page"
        const val MAX_NOTE = 2_000
        val RECENT_NS: Long = TimeUnit.MINUTES.toNanos(2)
    }
}
