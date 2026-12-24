package com.musicd.sharecard.android

import android.content.Context
import com.musicd.sharecard.Log
import com.musicd.sharecard.SeedHosts
import java.io.File
import java.io.IOException

/**
 * Speaker addresses typed in by hand, for a network where searching finds nothing. A
 * text file in the app's shared folder, so a file manager can edit it:
 * `Android/data/com.musicd.sharecard/files/hosts.txt`.
 */
object HostsFile {

    private const val TAG = "HostsFile"

    fun read(context: Context): List<String> {
        val file = File(context.getExternalFilesDir(null), SeedHosts.FILE_NAME)
        val hosts = try {
            SeedHosts.parse(if (file.isFile) file.readText() else "")
        } catch (e: IOException) {
            Log.w(TAG, "could not read ${file.path}: ${e.message}")
            emptyList()
        }
        if (hosts.isNotEmpty()) Log.i(TAG, "starting with hosts from the file: $hosts")
        return hosts
    }
}
