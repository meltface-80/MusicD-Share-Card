package com.musicd.sharecard.android

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.musicd.sharecard.Log
import com.musicd.sharecard.meta.QobuzAlbum

/** Keeps the app's own page in the window and hands every other link to Android. */
class LinkOpener(private val activity: Activity) : WebViewClient() {

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url ?: return false
        val own = CardService.instance?.app?.rootUrl
        if (own != null && url.toString().startsWith(own)) return false
        open(url)
        return true
    }

    /**
     * A Qobuz album goes to the Qobuz app by its own address first. The web address
     * opens the app as well, but on its home screen when it was not running.
     * [QobuzAlbum.appUri] builds that address only from an id this app looked up.
     */
    private fun open(url: Uri) {
        val app = QobuzAlbum.appUri(url.toString())
        if (app != null) {
            for (name in listOf(QobuzAlbum.APP_PACKAGE, null)) {
                if (start(Uri.parse(app), name)) {
                    LinkLog.note("$app -> ${name ?: "opened (no package)"}")
                    return
                }
            }
            LinkLog.note("$app -> nothing answered it; using the web link")
        }
        LinkLog.note("$url -> " + if (start(url, null)) "opened" else "NOTHING COULD OPEN IT")
    }

    private fun start(url: Uri, packageName: String?): Boolean = try {
        activity.startActivity(
            Intent(Intent.ACTION_VIEW, url)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .setPackage(packageName)
        )
        true
    } catch (e: Exception) {
        Log.d(TAG, "$url: ${e.message}")
        false
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        Log.w(TAG, "${request.url} did not load: ${error.description}")
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        Log.e(TAG, "the page's process ended, " + if (detail.didCrash()) "crashed" else "stopped by Android")
        return super.onRenderProcessGone(view, detail)
    }

    private companion object {
        const val TAG = "Window"
    }
}
