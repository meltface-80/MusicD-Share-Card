package com.musicd.sharecard.device

import java.io.Closeable

/**
 * Tells when a music app on this phone moves on to another song. Android says so by itself,
 * so nothing has to ask again and again.
 */
fun interface SongWatch {

    /** What one [app] is at now, and whether it is playing it. */
    data class Heard(val app: String, val title: String, val playing: Boolean)

    /**
     * Calls [changed] with each song that [app] starts, or that any app does when it is null, and
     * with the one it is at now. The same may be told several times over. Null where Android does
     * not let this app see what is playing.
     */
    fun start(app: String?, changed: (Heard) -> Unit): Closeable?

    companion object {
        val NONE = SongWatch { _, _ -> null }
    }
}
