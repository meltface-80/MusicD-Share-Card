package com.musicd.sharecard.library

import com.musicd.sharecard.Log

/**
 * The last few things a lookup tried and how each one ended, for /api/debug.
 *
 * A missing score or an empty screen cannot say why by itself; these lines do.
 * With a [tag], every line goes to the app's own log as well.
 */
internal class AttemptLog(private val max: Int, private val tag: String? = null) {

    private val lines = ArrayList<String>()

    fun note(line: String) {
        if (tag != null) Log.i(tag, line)
        synchronized(lines) {
            lines += line
            while (lines.size > max) lines.removeAt(0)
        }
    }

    fun all(): List<String> = synchronized(lines) { lines.toList() }
}
