package com.musicd.sharecard.android

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import com.musicd.sharecard.Log
import com.musicd.sharecard.device.DeviceAudio

/**
 * Asks Android what this phone is playing, and copies the answer as it is. What it
 * means is decided by [DeviceAudio] and `DeviceSource`, in `:core`, with tests.
 */
object DeviceSessions {

    private const val TAG = "Sessions"

    /** The setting is not in the SDK. This is its documented name. */
    private const val LISTENERS = "enabled_notification_listeners"

    /**
     * Throwable at every level: the report on what is wrong must not be stopped by
     * what is wrong.
     */
    fun read(context: Context): DeviceAudio.Report = try {
        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        if (manager == null) DeviceAudio.Report.UNSUPPORTED else ask(context, manager)
    } catch (e: Throwable) {
        Log.w(TAG, "this device would not say what it is playing", e)
        DeviceAudio.Report.UNSUPPORTED
    }

    /**
     * The call decides whether access is granted, because it is the system's own
     * answer. The setting is read only when nothing came back, which is what both a
     * quiet phone and a missing permission look like.
     */
    private fun ask(context: Context, manager: MediaSessionManager): DeviceAudio.Report {
        val listener = ComponentName(context, MediaAccess::class.java)
        val sessions = try {
            manager.getActiveSessions(listener)
        } catch (e: SecurityException) {
            Log.d(TAG, "refused: ${e.message}")
            return DeviceAudio.Report(
                DeviceAudio.Access.DENIED, emptyList(), note(context, listener, refused = true)
            )
        }
        if (sessions.isNotEmpty()) {
            return DeviceAudio.Report(
                DeviceAudio.Access.GRANTED, sessions.mapNotNull { describe(context, it) }
            )
        }
        val granted = context.packageName in listeners(context)
        return DeviceAudio.Report(
            if (granted) DeviceAudio.Access.GRANTED else DeviceAudio.Access.DENIED,
            emptyList(), note(context, listener, refused = false)
        )
    }

    private fun note(context: Context, listener: ComponentName, refused: Boolean): String {
        val packages = listeners(context)
        return DeviceAudio.listenerNote(
            component = listener.flattenToString(),
            listed = context.packageName in packages,
            total = packages.size,
            refused = refused
        )
    }

    /** Every app that may read notifications, as the system counts them. */
    private fun listeners(context: Context): List<String> = runCatching {
        Settings.Secure.getString(context.contentResolver, LISTENERS).orEmpty()
            .split(':')
            .mapNotNull { ComponentName.unflattenFromString(it.trim())?.packageName }
    }.getOrDefault(emptyList())

    /** Null for an app that will not answer, which must not cost the others. */
    private fun describe(context: Context, controller: MediaController): DeviceAudio.Session? = try {
        val metadata = controller.metadata
        DeviceAudio.Session(
            packageName = controller.packageName.orEmpty(),
            label = label(context, controller.packageName),
            state = stateName(controller.playbackState?.state),
            title = text(metadata, MediaMetadata.METADATA_KEY_TITLE),
            artist = text(
                metadata, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST
            ),
            album = text(metadata, MediaMetadata.METADATA_KEY_ALBUM),
            artUri = text(
                metadata, MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI
            ),
            artBitmap = bitmapSize(metadata),
            remote = isRemote(controller)
        )
    } catch (e: Throwable) {
        Log.w(TAG, "${controller.packageName} would not say what it is playing", e)
        null
    }

    /**
     * Whether the app is steering another device rather than playing here, as the
     * volume keys see it. An app that does not say is taken to be playing here.
     */
    private fun isRemote(controller: MediaController): Boolean = runCatching {
        controller.playbackInfo?.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE
    }.getOrDefault(false)

    /** The first of [keys] the app filled in. */
    private fun text(metadata: MediaMetadata?, vararg keys: String): String =
        keys.firstNotNullOfOrNull { key ->
            runCatching { metadata?.getString(key) }.getOrNull()?.takeIf { it.isNotEmpty() }
        }.orEmpty()

    /** How large the cover handed over is, or "" for none. */
    private fun bitmapSize(metadata: MediaMetadata?): String = runCatching {
        val art = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        if (art == null) "" else "${art.width}x${art.height}"
    }.getOrDefault("")

    /** What the app calls itself, where Android will say. */
    private fun label(context: Context, packageName: String?): String = runCatching {
        val packages = context.packageManager
        packages.getApplicationLabel(packages.getApplicationInfo(packageName.orEmpty(), 0)).toString()
    }.getOrDefault("")

    private fun stateName(state: Int?): String = when (state) {
        null -> ""
        PlaybackState.STATE_PLAYING -> "PLAYING"
        PlaybackState.STATE_PAUSED -> "PAUSED"
        PlaybackState.STATE_STOPPED -> "STOPPED"
        PlaybackState.STATE_BUFFERING -> "BUFFERING"
        PlaybackState.STATE_NONE -> "NONE"
        else -> "state $state"
    }
}
