package com.musicd.sharecard.android

import com.musicd.sharecard.Log

/**
 * The last few links handed to Android and what became of them. A link that opens
 * the wrong screen looks the same from outside whatever the cause.
 */
object LinkLog {

    private const val TAG = "Link"
    private const val MAX = 10

    private val lines = ArrayList<String>()

    fun note(line: String) {
        Log.i(TAG, line)
        synchronized(lines) {
            lines += line
            while (lines.size > MAX) lines.removeAt(0)
        }
    }

    fun lines(): List<String> = synchronized(lines) { lines.toList() }
}
