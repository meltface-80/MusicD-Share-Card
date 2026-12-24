package com.musicd.sharecard.log

import com.musicd.sharecard.describe
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The text file somebody saves to report a fault: the report on how things
 * stand, then the log leading up to it. [maxBytes] at most for both together.
 */
class DiagnosticsFile(
    private val log: EventLog?,
    private val version: String,
    private val maxBytes: Long = EventLog.MAX_BYTES
) {

    /** [report] asks every source, so it may fail; the log is then what is left to go on. */
    fun build(report: () -> JSONObject): ByteArray {
        val made = SimpleDateFormat("yyyy-MM-dd HH:mm:ss zzz", Locale.UK).format(Date())
        val found = try {
            asText(report())
        } catch (t: Throwable) {
            "The report could not be made: ${describe(t)}\n"
        }
        val head = Secrets.hide(
            "MusicD Share Card $version, diagnostics made $made\n\n$found\n$LOG_TITLE\n"
        ).toByteArray().take((maxBytes / 2).toInt()).toByteArray()
        return head + (log?.tail(maxBytes - head.size) ?: "No log is kept here.\n".toByteArray())
    }

    private fun asText(report: JSONObject): String = buildString {
        for (key in report.keys()) {
            append("== ").append(key).append(" ==\n")
            appendValue(report.get(key), "")
            append('\n')
        }
    }

    private fun StringBuilder.appendValue(value: Any, indent: String) {
        when (value) {
            is JSONArray -> for (i in 0 until value.length()) appendValue(value.get(i), indent)
            is JSONObject -> {
                val (nested, plain) = value.keys().asSequence().toList()
                    .partition { value.get(it) is JSONObject || value.get(it) is JSONArray }
                if (plain.isNotEmpty()) {
                    append(indent).append(plain.joinToString(", ") { "$it: ${value.get(it)}" }).append('\n')
                }
                for (key in nested) {
                    append(indent).append(key).append(":\n")
                    appendValue(value.get(key), "$indent  ")
                }
            }
            else -> append(indent).append(value.toString().replace("\n", "\n$indent  ")).append('\n')
        }
    }

    private companion object {
        const val LOG_TITLE = "== log, oldest first =="
    }
}
