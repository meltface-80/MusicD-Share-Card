package com.musicd.sharecard.android

import android.content.Intent
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import com.musicd.sharecard.Log

/**
 * What a page asks its browser for: a file to choose, and somewhere to complain.
 *
 * A WebView opens no file picker by itself, and an `<input type="file">` without
 * this does nothing at all. The page is always answered, with nothing when the
 * picker is cancelled or cannot open, or that input is dead for good.
 */
class PageChrome(private val openPicker: (Intent) -> Unit) : WebChromeClient() {

    private var pending: ValueCallback<Array<Uri>>? = null

    override fun onShowFileChooser(
        view: WebView?,
        callback: ValueCallback<Array<Uri>>?,
        params: FileChooserParams?
    ): Boolean {
        answer(null)
        val intent = params?.createIntent() ?: return false
        pending = callback
        return try {
            openPicker(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "nothing on this device can pick a file", e)
            answer(null)
            false
        }
    }

    fun answer(files: Array<Uri>?) {
        pending?.onReceiveValue(files)
        pending = null
    }

    override fun onConsoleMessage(message: ConsoleMessage): Boolean {
        val line = "${message.message()} (${message.sourceId()}:${message.lineNumber()})"
        if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) Log.w(TAG, line) else Log.d(TAG, line)
        return true
    }

    private companion object {
        const val TAG = "Page"
    }
}
