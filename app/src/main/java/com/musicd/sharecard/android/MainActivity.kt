package com.musicd.sharecard.android

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import com.musicd.sharecard.Log

/**
 * The window: a WebView showing the page every other device in the house gets.
 *
 * There is no other screen, because it would be a second drawing of the same card.
 */
class MainActivity : Activity() {

    /**
     * The page sent somebody to Android's Settings and is owed a look when they come
     * back. False on every other return: opening the app again is not a request for
     * another card.
     */
    private var settingsOpened = false

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var message: TextView
    private val chrome = PageChrome { startActivityForResult(it, FILE_CHOOSER) }
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.i(TAG, "window opened")
        message = TextView(this).apply {
            setPadding(PADDING, PADDING, PADDING, PADDING)
            setTextColor(getColor(R.color.ink))
            textSize = MESSAGE_SP
        }
        web = buildWebView()
        root = FrameLayout(this).apply { setBackgroundColor(getColor(R.color.background)) }
        setContentView(root)

        askForNotificationPermission()
        startForegroundService(Intent(this, CardService::class.java))

        // Before anything else can take its place.
        val crash = CrashLog.read(this)
        if (crash == null) {
            showPage()
        } else {
            root.addView(CrashScreen.build(this, crash) {
                CrashLog.clear(this)
                showPage()
            })
        }
    }

    // The only page it loads is this app's own; every other link leaves the window.
    @SuppressLint("SetJavaScriptEnabled")
    private fun buildWebView() = WebView(this).apply {
        visibility = View.GONE
        setBackgroundColor(getColor(R.color.background))
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.builtInZoomControls = false
        webViewClient = LinkOpener(this@MainActivity)
        webChromeClient = chrome
        addJavascriptInterface(
            ShareBridge(this@MainActivity) { settingsOpened = true }, ShareBridge.NAME
        )
    }

    private fun showPage() {
        root.removeAllViews()
        root.addView(web)
        root.addView(message)
        message.setText(R.string.starting)
        waitForServer(System.currentTimeMillis())
    }

    /** The service owns the server, and may not have its port yet when this opens. */
    private fun waitForServer(startedAt: Long) {
        val url = CardService.instance?.app?.rootUrl
        if (url != null) {
            Log.i(TAG, "loading $url")
            message.visibility = View.GONE
            web.visibility = View.VISIBLE
            web.loadUrl(url)
        } else if (System.currentTimeMillis() - startedAt > SERVER_WAIT_MS) {
            val why = CardService.instance?.startupError
            Log.e(TAG, "gave up waiting for the server: $why")
            message.text = if (why == null) getString(R.string.no_server) else getString(R.string.server_failed, why)
        } else {
            main.postDelayed({ waitForServer(startedAt) }, SERVER_POLL_MS)
        }
    }

    /** From Android 13. Refused, the app works and only its notification is missing. */
    private fun askForNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return
        requestPermissions(arrayOf(permission), NOTIFICATION_PERMISSION)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == FILE_CHOOSER) {
            chrome.answer(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
        }
    }

    /**
     * Window focus and not an activity result: Settings may open in a task of its
     * own, and Android then reports "cancelled" as it opens rather than as it closes.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || !settingsOpened) return
        settingsOpened = false
        Log.i(TAG, "back from Settings")
        web.evaluateJavascript("window.shareCardReturned && window.shareCardReturned()", null)
    }

    /** The page is told of each press of a volume key, and Android then does with it what it always does. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode in VOLUME_KEYS) {
            if (event.repeatCount == 0) Log.d(TAG, "volume key ${KeyEvent.keyCodeToString(event.keyCode)}")
            web.evaluateJavascript("window.shareCardTurned && window.shareCardTurned()", null)
        }
        return super.dispatchKeyEvent(event)
    }

    /** The service goes on: closing the window must not take the card off the network. */
    override fun onDestroy() {
        Log.i(TAG, "window closed")
        main.removeCallbacksAndMessages(null)
        chrome.answer(null)
        root.removeAllViews()
        web.destroy()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "Window"
        const val NOTIFICATION_PERMISSION = 1
        const val FILE_CHOOSER = 2
        const val SERVER_WAIT_MS = 10_000L
        const val SERVER_POLL_MS = 100L
        const val PADDING = 64
        const val MESSAGE_SP = 15f
        val VOLUME_KEYS = setOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN)
    }
}
