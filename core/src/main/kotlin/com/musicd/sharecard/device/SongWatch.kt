package com.musicd.sharecard.device

import java.io.Closeable

/**
 * Tells when a music app on this phone moves on to another song. Android says so by itself,
 * so nothing has to ask again and again.
 */
fun interface SongWatch {

    /**
     * Calls [changed] with the title of each song [app] starts, and of the one it is at now.
     * Null where Android does not let this app see what is playing.
     */
    fun start(app: String, changed: (title: String) -> Unit): Closeable?

    companion object {
        val NONE = SongWatch { _, _ -> null }
    }
}
