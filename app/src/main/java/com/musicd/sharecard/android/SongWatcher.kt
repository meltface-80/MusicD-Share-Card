package com.musicd.sharecard.android

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import com.musicd.sharecard.Log
import com.musicd.sharecard.device.SongWatch
import com.musicd.sharecard.device.SongWatch.Heard
import java.io.Closeable

/** Passes on what Android says about the music apps' songs. What to do about it is decided in `:core`. */
class SongWatcher(private val context: Context) : SongWatch {

    override fun start(app: String?, changed: (Heard) -> Unit): Closeable? = try {
        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        Watch(manager, ComponentName(context, MediaAccess::class.java), app, changed).also { it.begin() }
    } catch (e: Throwable) {
        // A SecurityException when notification access is off.
        Log.w(TAG, "cannot hear what ${app ?: "this phone"} plays: $e")
        null
    }

    private class Watch(
        private val manager: MediaSessionManager,
        private val listener: ComponentName,
        private val app: String?,
        private val changed: (Heard) -> Unit
    ) : MediaSessionManager.OnActiveSessionsChangedListener, Closeable {

        private val main = Handler(Looper.getMainLooper())
        private var heard: List<Ear> = emptyList()
        private var isClosed = false

        fun begin() {
            manager.addOnActiveSessionsChangedListener(this, listener, main)
            follow(manager.getActiveSessions(listener))
        }

        /** An app may be closed and opened again, and has another session then. */
        override fun onActiveSessionsChanged(controllers: MutableList<MediaController>?) = follow(controllers.orEmpty())

        /** Whoever is told may be about to close this, so nothing is told from inside the lock. */
        private fun follow(controllers: List<MediaController>) = listenTo(controllers).forEach { it.tell() }

        @Synchronized
        private fun listenTo(controllers: List<MediaController>): List<Ear> {
            if (isClosed) return emptyList()
            heard.forEach { it.stop() }
            heard = controllers.filter { app == null || it.packageName == app }.map { Ear(it, changed) }
            heard.forEach { it.start(main) }
            return heard
        }

        @Synchronized
        override fun close() {
            isClosed = true
            manager.removeOnActiveSessionsChangedListener(this)
            heard.forEach { it.stop() }
            heard = emptyList()
        }
    }

    /** One app's session. Android does not say which of them a callback is about. */
    private class Ear(
        private val session: MediaController,
        private val changed: (Heard) -> Unit
    ) : MediaController.Callback() {

        fun start(on: Handler) = session.registerCallback(this, on)

        fun tell() = tell(session.metadata, session.playbackState)

        fun stop() = session.unregisterCallback(this)

        override fun onMetadataChanged(metadata: MediaMetadata?) = tell(metadata, session.playbackState)

        override fun onPlaybackStateChanged(state: PlaybackState?) = tell(session.metadata, state)

        /** Loading the next song is playing, too. */
        private fun tell(metadata: MediaMetadata?, state: PlaybackState?) {
            if (metadata == null) return
            val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
            val playing = state?.state == PlaybackState.STATE_PLAYING || state?.state == PlaybackState.STATE_BUFFERING
            changed(Heard(session.packageName.orEmpty(), title, playing))
        }
    }

    private companion object {
        const val TAG = "Sessions"
    }
}
