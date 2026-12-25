package com.musicd.sharecard.android

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import com.musicd.sharecard.Log
import java.io.Closeable

/** Listens to every media session there is of one app, or of all of them. */
class SessionWatch private constructor(
    private val manager: MediaSessionManager,
    private val listener: ComponentName,
    private val app: String?,
    private val gone: () -> Unit,
    private val ear: (MediaController) -> Ear
) : MediaSessionManager.OnActiveSessionsChangedListener, Closeable {

    /** Listens to one session. Android does not say which of them a callback is about. */
    abstract class Ear(protected val session: MediaController) : MediaController.Callback() {

        /** Tells how it is now. */
        abstract fun tell()

        fun start(on: Handler) = session.registerCallback(this, on)

        fun stop() = session.unregisterCallback(this)
    }

    private val main = Handler(Looper.getMainLooper())
    private var heard: List<Ear> = emptyList()
    private var isClosed = false

    private fun begin() {
        manager.addOnActiveSessionsChangedListener(this, listener, main)
        follow(manager.getActiveSessions(listener))
    }

    /** An app may be closed and opened again, and has another session then. */
    override fun onActiveSessionsChanged(controllers: MutableList<MediaController>?) = follow(controllers.orEmpty())

    /** Whoever is told may be about to close this, so nothing is told from inside the lock. */
    private fun follow(controllers: List<MediaController>) {
        val ears = listenTo(controllers)
        if (ears.isEmpty()) gone() else ears.forEach { it.tell() }
    }

    /** Has every session tell how it is now. */
    fun tellAgain() = synchronized(this) { heard }.forEach { it.tell() }

    @Synchronized
    private fun listenTo(controllers: List<MediaController>): List<Ear> {
        if (isClosed) return emptyList()
        heard.forEach { it.stop() }
        heard = controllers.filter { app == null || it.packageName == app }.map(ear)
        heard.forEach { it.start(main) }
        Log.d(TAG, "listening to ${heard.size} session(s) of ${app ?: "this phone"}")
        return heard
    }

    @Synchronized
    override fun close() {
        isClosed = true
        manager.removeOnActiveSessionsChangedListener(this)
        heard.forEach { it.stop() }
        heard = emptyList()
    }

    companion object {
        private const val TAG = "Sessions"

        /** [gone] when there is no such session. Null where Android does not let this app see what is playing. */
        fun start(
            context: Context, app: String?, gone: () -> Unit = {}, ear: (MediaController) -> Ear
        ): SessionWatch? = try {
            val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            SessionWatch(manager, ComponentName(context, MediaAccess::class.java), app, gone, ear).also { it.begin() }
        } catch (e: Throwable) {
            // A SecurityException when notification access is off.
            Log.w(TAG, "cannot hear what ${app ?: "this phone"} plays: $e")
            null
        }
    }
}
