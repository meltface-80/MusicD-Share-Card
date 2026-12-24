package com.musicd.sharecard.android

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * Hands a downloaded APK to Android's installer, which asks before it replaces this
 * app. Everything before that is `Updater`, in `:core`, where it is tested.
 *
 * The first time, Android also asks for "Install unknown apps" to be allowed.
 */
object ApkInstaller {

    /** The one folder an update is downloaded into; `file_paths.xml` names it too. */
    fun downloadDir(context: Context): File = File(context.cacheDir, "updates")

    /** Throws when the installer cannot open, so that the page can say so. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.shares", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                // Another process reads the file, and a service has no task of its own.
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
