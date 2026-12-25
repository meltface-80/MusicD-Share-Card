package com.musicd.sharecard.device

import com.musicd.sharecard.Changes
import java.io.Closeable

/**
 * Counts what Android tells of, for a page that waits for it.
 *
 * It listens only while a page is waiting. A change that nobody waited for is the last one it
 * hears, and is what the next question is answered with.
 */
internal class Hearing<T>(
    /** Begins to listen, and tells at once how it is now. Null where Android tells nothing. */
    private val begin: ((T) -> Unit) -> Closeable?,
    /** Whether that is something else than what was told before. Never asked by two at once. */
    private val isNews: (T) -> Boolean
) {

    /** [follows] is false where Android tells nothing, and then there is nothing to wait for. */
    data class Count(val have: Int, val follows: Boolean)

    private val changes = Changes()
    private var ear: Closeable? = null
    private var waiting = 0

    /** Now, or once it is something else than [have], but after [waitMs] in any case. */
    fun after(have: Int?, waitMs: Long): Count {
        if (!listen()) return Count(changes.now, follows = false)
        try {
            return Count(if (have == null) changes.now else changes.after(have, waitMs), follows = true)
        } finally {
            synchronized(this) { waiting-- }
        }
    }

    @Synchronized
    private fun listen(): Boolean {
        waiting++
        if (ear == null) ear = begin(::heard)
        if (ear == null) waiting--
        return ear != null
    }

    @Synchronized
    private fun heard(now: T) {
        if (!isNews(now)) return
        changes.tell()
        if (waiting > 0) return
        ear?.close()
        ear = null
    }
}
