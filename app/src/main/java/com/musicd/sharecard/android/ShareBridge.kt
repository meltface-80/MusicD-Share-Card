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
import android.util.Log
import android.webkit.JavascriptInterface
import androidx.core.content.FileProvider
import com.musicd.sharecard.device.CardFile
import com.musicd.sharecard.roon.RoonApp
import java.io.File

/**
 * What the page asks this app to do that a page cannot do for itself.
 *
 * COPY PUTS THE PICTURE ON THE CLIPBOARD, AND FOR A LONG TIME THIS FILE SAID
 * THAT COULD NOT BE DONE. An image goes on Android's clipboard as a content://
 * address, and the claim here was that the app being pasted into holds no grant
 * to read ours. Android gives it one: when an app pastes, the system passes on
 * read access to the address, provided the provider allows that, and ours does
 * (`grantUriPermissions` in the manifest). What failed on a real phone was the
 * WebView's OWN `navigator.clipboard.write`, which is a different thing, so the
 * page calls [copyImage] in the app and never that.
 *
 * It replaced a Share button, and nothing here opens the share sheet now.
 *
 * NOT TESTED. There is no device in this repository. It is the same call the
 * owner's other Android apps make.
 */
class ShareBridge(
    private val activity: Activity,
    /** A Settings screen was opened from the page; see MainActivity. */
    private val onSettingsOpened: () -> Unit = {}
) {

    companion object {
        private const val TAG = "ShareBridge"
        const val NAME = "MusicDShare"

        /** Emptied before each copy so the cache cannot grow without bound. */
        private const val SHARE_DIR = "shared"
    }

    private fun decode(base64: String): ByteArray? = try {
        Base64.decode(base64, Base64.DEFAULT)
    } catch (e: Exception) {
        Log.w(TAG, "the page sent something that is not base64", e)
        null
    }

    private fun copyText(text: String): Boolean = try {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("MusicD Share Card", text))
        true
    } catch (e: Exception) {
        Log.w(TAG, "copy text failed", e)
        false
    }

    /**
     * The card on the clipboard as a picture. False when Android would not take
     * it, so the page can say so.
     *
     * [base64] because a `blob:` URL means nothing outside the page: the bytes
     * have to be read there and handed over.
     */
    @JavascriptInterface
    fun copyImage(base64: String, fileName: String): Boolean = try {
        val bytes = decode(base64)
        if (bytes == null || bytes.isEmpty()) false else {
            val uri = FileProvider.getUriForFile(
                activity, "${activity.packageName}.shares", write(bytes, fileName)
            )
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newUri(activity.contentResolver, "Share card", uri))
            true
        }
    } catch (e: Exception) {
        Log.w(TAG, "copy image failed", e)
        false
    }

    /**
     * Android's switch for "let this app see what is playing", as near to it as
     * this version of Android will go.
     *
     * THREE DOORS, MOST DIRECT FIRST. From Android 11 one app's own switch can
     * be opened directly; before that there is only the list of every app; and
     * a build of Android that carries neither still has the app's own page. The
     * path in words has been on the screen all along, and it is four levels
     * deep in a menu every manufacturer rearranges.
     *
     * NOT TESTED. There is no device in this repository.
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

    /**
     * This app's own page in Settings, which is where "Allow restricted
     * settings" hides — behind the three dots, and only once Android has
     * refused the switch above.
     */
    @JavascriptInterface
    fun openAppInfo() = openFirst(listOf(appInfo()))

    private fun appInfo() = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", activity.packageName, null)
    )

    /** Somewhere the answer may change, so the page is asked to look again. */
    private fun openFirst(doors: List<Intent>) {
        activity.runOnUiThread {
            for (door in doors) {
                try {
                    activity.startActivity(door)
                    onSettingsOpened()
                    return@runOnUiThread
                } catch (e: Exception) {
                    Log.w(TAG, "nothing here opens ${door.action}", e)
                }
            }
        }
    }

    /**
     * Open whichever Roon app is installed, with the record's name ready to
     * paste. False when neither is, so the page can say so.
     *
     * NOT A LINK TO THE RECORD, because Roon has none — see [RoonApp], which
     * also decides which app is tried first and what is copied.
     */
    @JavascriptInterface
    fun openRoon(artist: String, album: String): Boolean {
        val coreHere = CardService.instance?.app?.roon?.isPaired == true
        for (name in RoonApp.order(coreHere)) {
            try {
                val launch = activity.packageManager.getLaunchIntentForPackage(name) ?: continue
                copyText(RoonApp.searchText(artist, album))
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

    /** Holds exactly the card that is on the clipboard, until the next one. */
    private fun write(bytes: ByteArray, fileName: String): File {
        val dir = File(activity.cacheDir, SHARE_DIR)
        dir.listFiles()?.forEach { it.delete() }
        dir.mkdirs()
        return File(dir, CardFile.name(fileName)).apply { writeBytes(bytes) }
    }
}
