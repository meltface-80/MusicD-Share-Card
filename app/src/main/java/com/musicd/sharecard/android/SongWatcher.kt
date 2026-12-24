package com.musicd.sharecard.android

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import com.musicd.sharecard.Log
import com.musicd.sharecard.device.SongWatch
import java.io.Closeable

/** Passes on what Android says about one app's songs. What to do about it is decided in `:core`. */
class SongWatcher(private val context: Context) : SongWatch {

    override fun start(app: String, changed: (title: String) -> Unit): Closeable? = try {
        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        Watch(manager, ComponentName(context, MediaAccess::class.java), app, changed).also { it.begin() }
    } catch (e: Throwable) {
        // A SecurityException when notification access is off.
        Log.w(TAG, "cannot hear what $app plays: $e")
        null
    }

    private class Watch(
        private val manager: MediaSessionManager,
        private val listener: ComponentName,
        private val app: String,
        private val changed: (String) -> Unit
    ) : MediaController.Callback(), MediaSessionManager.OnActiveSessionsChangedListener, Closeable {

        private val main = Handler(Looper.getMainLooper())
        private var heard: MediaController? = null

        fun begin() {
            manager.addOnActiveSessionsChangedListener(this, listener, main)
            follow(manager.getActiveSessions(listener))
        }

        /** The app may be closed and opened again, and has another session then. */
        override fun onActiveSessionsChanged(controllers: MutableList<MediaController>?) = follow(controllers.orEmpty())

        @Synchronized
        private fun follow(controllers: List<MediaController>) {
            heard?.unregisterCallback(this)
            heard = controllers.firstOrNull { it.packageName == app }
            heard?.registerCallback(this, main)
            heard?.metadata?.let(::tell)
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            metadata?.let(::tell)
        }

        private fun tell(metadata: MediaMetadata) =
            changed(metadata.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty())

        @Synchronized
        override fun close() {
            manager.removeOnActiveSessionsChangedListener(this)
            heard?.unregisterCallback(this)
            heard = null
        }
    }

    private companion object {
        const val TAG = "Sessions"
    }
}
