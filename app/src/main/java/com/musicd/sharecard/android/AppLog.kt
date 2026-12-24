package com.musicd.sharecard.android

import android.content.Context
import android.os.Build
import com.musicd.sharecard.Log
import com.musicd.sharecard.log.EventLog
import java.io.File

/**
 * The app's log: Android's own, and the file a saved diagnostics file carries.
 *
 * Started before anything else runs, so that what goes wrong while starting is in
 * it. Everything it keeps is in the app's private storage until somebody saves it.
 */
object AppLog {

    private const val TAG = "App"

    lateinit var events: EventLog
        private set

    fun start(context: Context) {
        events = EventLog(File(context.filesDir, "log"))
        Log.sink = Log.Sink { level, tag, message, error ->
            toLogcat(level, "MusicDCard/$tag", message, error)
            events.write(level, tag, message, error)
        }
        Log.debug = true
        Log.i(
            TAG, "started ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) on Android " +
                "${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}"
        )
    }

    private fun toLogcat(level: Char, tag: String, message: String, error: Throwable?) {
        when (level) {
            'D' -> android.util.Log.d(tag, message, error)
            'I' -> android.util.Log.i(tag, message, error)
            'W' -> android.util.Log.w(tag, message, error)
            else -> android.util.Log.e(tag, message, error)
        }
    }
}
