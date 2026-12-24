package com.musicd.sharecard.device

import com.musicd.sharecard.Changes
import java.io.Closeable

/**
 * Counts how often the music on this phone has moved on, for a page that shows it.
 *
 * It listens only while a page is waiting. A change that nobody waited for is the last one it
 * hears, and is what the next question is answered with.
 */
class PhoneMusic(private val watch: SongWatch) {

    /** [follows] is false where Android tells nothing, and then there is nothing to wait for. */
    data class Count(val have: Int, val follows: Boolean)

    private val changes = Changes()
    private val last = HashMap<String, SongWatch.Heard>()
    private var hearing: Closeable? = null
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
        if (hearing == null) hearing = watch.start(null, ::heard)
        if (hearing == null) waiting--
        return hearing != null
    }

    @Synchronized
    private fun heard(now: SongWatch.Heard) {
        if (last.put(now.app, now) == now) return
        changes.tell()
        if (waiting > 0) return
        hearing?.close()
        hearing = null
    }
}
