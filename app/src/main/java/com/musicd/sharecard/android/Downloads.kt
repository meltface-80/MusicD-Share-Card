package com.musicd.sharecard.android

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import com.musicd.sharecard.Log
import com.musicd.sharecard.device.CardFile
import java.io.File
import java.io.IOException

/**
 * Puts a text file in the phone's Downloads folder, where any app can find it.
 *
 * From Android 10 the system does this for any app. Before that it needs a
 * permission, which is asked for the first time.
 */
class Downloads(private val activity: Activity) {

    /** What went wrong, for the page to show, or "" when it is saved. */
    fun save(text: String, rawName: String): String = try {
        val name = CardFile.name(rawName, ".txt")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) toMediaStore(text, name) else toFolder(text, name)
    } catch (e: Exception) {
        Log.w(TAG, "could not save $rawName", e)
        e.message ?: "Android would not save it"
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun toMediaStore(text: String, name: String): String {
        val files = activity.contentResolver
        val details = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val address = files.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, details)
            ?: throw IOException("Android gave no place to save it")
        val out = files.openOutputStream(address) ?: throw IOException("Android would not open the file")
        out.use { it.write(text.toByteArray()) }
        Log.i(TAG, "saved $name")
        return ""
    }

    @Suppress("DEPRECATION")
    private fun toFolder(text: String, name: String): String {
        val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (activity.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            activity.runOnUiThread { activity.requestPermissions(arrayOf(permission), ASKING) }
            return "Allow access to files, then press the button again."
        }
        val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        folder.mkdirs()
        File(folder, name).writeText(text)
        Log.i(TAG, "saved $name")
        return ""
    }

    private companion object {
        const val TAG = "Downloads"
        const val ASKING = 3
    }
}
