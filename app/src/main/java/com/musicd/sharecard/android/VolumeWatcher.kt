package com.musicd.sharecard.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.session.MediaController
import androidx.core.content.ContextCompat
import com.musicd.sharecard.device.VolumeWatch
import com.musicd.sharecard.device.VolumeWatch.Level
import java.io.Closeable

/** Passes on how loud an app is, on this phone or on the player it is steering. */
class VolumeWatcher(private val context: Context) : VolumeWatch {

    override fun start(app: String, changed: (Level) -> Unit): Closeable? {
        val sessions = SessionWatch.start(context, app, gone = { changed(VolumeWatch.SILENT) }) {
            VolumeEar(it, changed)
        } ?: return null
        val phone = PhoneTurned { sessions.tellAgain() }
        ContextCompat.registerReceiver(
            context, phone, IntentFilter(VOLUME_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        return Closeable {
            context.unregisterReceiver(phone)
            sessions.close()
        }
    }

    private class VolumeEar(
        session: MediaController,
        private val changed: (Level) -> Unit
    ) : SessionWatch.Ear(session) {

        override fun tell() = tell(session.playbackInfo)

        override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) = tell(info)

        private fun tell(info: MediaController.PlaybackInfo?) {
            if (info == null) return
            val isElsewhere = info.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE
            changed(Level(info.currentVolume, info.maxVolume, isElsewhere))
        }
    }

    /** A session that plays here is not told when the phone itself is turned up or down. */
    private class PhoneTurned(private val turned: () -> Unit) : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = turned()
    }

    private companion object {
        /** The name is not in the SDK. Android sends it with every change of a volume. */
        const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
    }
}
