package com.musicd.sharecard.android

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import com.musicd.sharecard.device.SongWatch
import com.musicd.sharecard.device.SongWatch.Heard
import java.io.Closeable

/** Passes on what Android says about the music apps' songs. What to do about it is decided in `:core`. */
class SongWatcher(private val context: Context) : SongWatch {

    override fun start(app: String?, changed: (Heard) -> Unit): Closeable? =
        SessionWatch.start(context, app) { SongEar(it, changed) }

    private class SongEar(session: MediaController, private val changed: (Heard) -> Unit) : SessionWatch.Ear(session) {

        override fun tell() = tell(session.metadata, session.playbackState)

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
}
