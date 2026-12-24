package com.musicd.sharecard.android

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Base64
import android.webkit.JavascriptInterface
import androidx.core.content.FileProvider
import com.musicd.sharecard.Log
import com.musicd.sharecard.device.CardFile
import com.musicd.sharecard.roon.RoonApp
import java.io.File

/** What the page asks this app to do that a page cannot do for itself. See `shell.js`. */
class ShareBridge(
    private val activity: Activity,
    /** A Settings screen was opened from the page. */
    private val onSettingsOpened: () -> Unit
) {

    private val downloads = Downloads(activity)
    private val clipboard get() = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    /**
     * The card on the clipboard as a picture. False when Android would not take it.
     *
     * It goes there as an address this app serves, and Android lets the app it is
     * pasted into read that. The page sends the bytes because an address of its own
     * means nothing outside it.
     */
    @JavascriptInterface
    fun copyImage(base64: String, fileName: String): Boolean = try {
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        require(bytes.isNotEmpty()) { "the page sent an empty picture" }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.shares", keep(bytes, fileName))
        clipboard.setPrimaryClip(ClipData.newUri(activity.contentResolver, "Share card", uri))
        Log.i(TAG, "copied a picture of ${bytes.size} bytes")
        true
    } catch (e: Exception) {
        Log.w(TAG, "could not copy the picture", e)
        false
    }

    /** Only the card that is on the clipboard, until the next one. */
    private fun keep(bytes: ByteArray, fileName: String): File {
        val dir = File(activity.cacheDir, SHARE_DIR)
        dir.listFiles()?.forEach { it.delete() }
        dir.mkdirs()
        return File(dir, CardFile.name(fileName, ".png")).apply { writeBytes(bytes) }
    }

    /** Saves [text] in the phone's Downloads. What went wrong, or "". */
    @JavascriptInterface
    fun saveText(text: String, fileName: String): String = downloads.save(text, fileName)

    /**
     * Android's switch for letting this app see what is playing, as near to it as
     * this version of Android goes: the switch itself, the list it is in, or this
     * app's own page.
     */
    @JavascriptInterface
    fun openNotificationAccess() {
        val doors = ArrayList<Intent>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            doors += Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(activity, MediaAccess::class.java).flattenToString()
            )
        }
        doors += Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        doors += appInfo()
        openFirst(doors)
    }

    /** This app's page in Settings, where "Allow restricted settings" is. */
    @JavascriptInterface
    fun openAppInfo() = openFirst(listOf(appInfo()))

    private fun appInfo() = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", activity.packageName, null)
    )

    private fun openFirst(doors: List<Intent>) {
        activity.runOnUiThread {
            if (doors.any(::opens)) onSettingsOpened()
        }
    }

    private fun opens(door: Intent): Boolean = try {
        activity.startActivity(door)
        Log.i(TAG, "opened ${door.action}")
        true
    } catch (e: Exception) {
        Log.w(TAG, "nothing here opens ${door.action}", e)
        false
    }

    /** Whether there is a Roon app here for [openRoon] to open. */
    @JavascriptInterface
    fun hasRoon(): Boolean = RoonApp.PACKAGES.any(activity::hasApp)

    /**
     * Opens whichever Roon app is installed with the record's name ready to paste,
     * because Roon has no links to a record. False when neither is installed.
     */
    @JavascriptInterface
    fun openRoon(artist: String, album: String): Boolean {
        val coreHere = CardService.instance?.app?.roon?.isPaired == true
        for (name in RoonApp.order(coreHere)) {
            val launch = activity.packageManager.getLaunchIntentForPackage(name) ?: continue
            try {
                clipboard.setPrimaryClip(
                    ClipData.newPlainText("MusicD Share Card", RoonApp.searchText(artist, album))
                )
                activity.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                LinkLog.note("$name -> opened (Roon takes no link to a record)")
                return true
            } catch (e: Exception) {
                Log.w(TAG, "$name would not open", e)
            }
        }
        LinkLog.note("Roon -> neither app could be opened")
        return false
    }

    companion object {
        private const val TAG = "Bridge"
        const val NAME = "MusicDShare"
        private const val SHARE_DIR = "shared"
    }
}
