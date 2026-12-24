package com.musicd.sharecard.android

import android.content.Context
import android.os.Build
import com.musicd.sharecard.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The last crash, kept so that the next start can say what happened.
 *
 * Android ends a process without a word, and "it just closes" cannot be acted on.
 */
object CrashLog {

    private const val TAG = "Crash"
    private const val FILE_NAME = "last-crash.txt"

    /** A runaway recursion has a trace without end. */
    private const val MAX_CHARS = 24_000

    fun install(context: Context) {
        val files = context.applicationContext.filesDir
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Never let the crash handler become the crash.
            runCatching {
                Log.e(TAG, "the app is closing, on thread \"${thread.name}\"", error)
                File(files, FILE_NAME).writeText(report(thread, error))
            }
            // Android's own handler ends the process, so it has to be told as well.
            previous?.uncaughtException(thread, error)
        }
    }

    private fun report(thread: Thread, error: Throwable): String {
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }
        val at = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.UK).format(Date())
        return """
            |MusicD Share Card ${BuildConfig.VERSION_NAME}
            |$at on thread "${thread.name}"
            |Android ${Build.VERSION.SDK_INT} · ${Build.MANUFACTURER} ${Build.MODEL}
            |
            |$trace
        """.trimMargin().take(MAX_CHARS)
    }

    fun read(context: Context): String? = try {
        File(context.filesDir, FILE_NAME).takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        Log.w(TAG, "could not read the last crash", e)
        null
    }

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE_NAME).delete() }
    }
}
