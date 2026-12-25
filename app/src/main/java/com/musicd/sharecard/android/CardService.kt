package com.musicd.sharecard.android

import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.IBinder
import com.musicd.sharecard.Log
import com.musicd.sharecard.ShareCardApp
import com.musicd.sharecard.api.Assets
import com.musicd.sharecard.describe
import com.musicd.sharecard.device.DeviceAudio
import com.musicd.sharecard.discover.FilePlayHistory
import com.musicd.sharecard.roon.RoonClient
import java.io.File
import java.io.IOException

/**
 * The card server, in a foreground service: other devices open the page while this
 * one's screen is off, and Android stops a background service without warning.
 */
class CardService : Service() {

    @Volatile
    var app: ShareCardApp? = null
        private set

    /** Why the server did not come up, for the window to show. */
    @Volatile
    var startupError: String? = null
        private set

    private var multicastLock: WifiManager.MulticastLock? = null
    private val notice = CardNotice(this)

    /** What the lookups found. Read on first use, not while the service starts. */
    private val cache by lazy { CacheFile(this) }

    /**
     * startForeground comes before anything else. Android ends the process, silently,
     * if it has not been called within about five seconds of the start, so nothing
     * that might take time may run ahead of it. The rest goes on a thread.
     */
    override fun onCreate() {
        super.onCreate()
        startForeground(CardNotice.ID, notice.build(getString(R.string.starting)))
        instance = this
        Log.i(TAG, "service started")
        Thread({ startUp() }, "sharecard-startup").apply { isDaemon = true }.start()
    }

    private fun startUp() {
        try {
            takeMulticastLock()
            val started = build().also { it.start() }
            app = started
            // The address to type into another device.
            notice.update(started.lanUrls().firstOrNull() ?: getString(R.string.ready))
        } catch (e: Throwable) {
            // Throwable: a class that will not load is an Error, and the window
            // needs the reason more than Android needs a crash.
            Log.e(TAG, "the card server could not start", e)
            startupError = describe(e)
            notice.update(getString(R.string.start_failed))
        }
    }

    private fun build() = ShareCardApp(
        assets = Assets(::asset),
        seedHosts = HostsFile.read(this),
        version = BuildConfig.VERSION_NAME,
        hostNotes = {
            CrashLog.read(this)?.let { listOf("Last crash:\n$it") }.orEmpty() +
                LinkLog.lines().map { "Link: $it" }
        },
        deviceAudio = DeviceAudio { DeviceSessions.read(this) },
        tokenStore = RoonTokenFile(this),
        pin = PinFile(this)::read,
        roonMulticastLock = object : RoonClient.MulticastLock {
            override fun acquire() = takeMulticastLock()

            // Kept for the life of the service: Roon looks again on every reconnect.
            override fun release() = Unit
        },
        updateInstaller = ShareCardApp.UpdateInstaller(
            downloadDir = ApkInstaller.downloadDir(this),
            install = { apk -> ApkInstaller.install(this, apk) }
        ),
        cacheStore = cache,
        settingsStore = SettingsFile(this),
        history = FilePlayHistory(File(filesDir, "history.json")),
        events = AppLog.events,
        spotifyStore = SpotifyFile(this),
        libraryDir = File(filesDir, "library"),
        songWatch = SongWatcher(this),
        volumeWatch = VolumeWatcher(this),
        isInstalled = ::hasApp
    )

    /** Null for a name that is not there: it came off the network, and is a 404. */
    private fun asset(path: String): ByteArray? = try {
        assets.open("web/$path").use { it.readBytes() }
    } catch (e: IOException) {
        Log.d(TAG, "no page file $path: ${e.message}")
        null
    }

    /** Restarted if Android ends it: being reachable is the point. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        Log.i(TAG, "service stopping")
        // Whatever was looked up in the last few seconds is still only in memory.
        runCatching { cache.flush() }
        app?.stop()
        app = null
        runCatching { multicastLock?.release() }
        multicastLock = null
        instance = null
        super.onDestroy()
    }

    /**
     * Without it Android drops every multicast reply, and discovery finds nothing on
     * a network full of players. Asked for by two searches, and held once.
     */
    @Synchronized
    private fun takeMulticastLock() {
        if (multicastLock?.isHeld == true) return
        try {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wifi.createMulticastLock("musicd-sharecard").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "no multicast lock, so discovery may find nothing", e)
        }
    }

    companion object {
        private const val TAG = "Service"

        /** The running service, for the window to read its address off. */
        @Volatile
        var instance: CardService? = null
            private set
    }
}
