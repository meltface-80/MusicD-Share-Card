package com.musicd.sharecard

import com.musicd.sharecard.api.ArtProxy
import com.musicd.sharecard.api.Assets
import com.musicd.sharecard.api.CardApi
import com.musicd.sharecard.device.DeviceAudio
import com.musicd.sharecard.device.DeviceSource
import com.musicd.sharecard.device.SongWatch
import com.musicd.sharecard.device.VolumeWatch
import com.musicd.sharecard.discover.Alike
import com.musicd.sharecard.discover.Editorial
import com.musicd.sharecard.discover.GenreLookup
import com.musicd.sharecard.discover.NewMusic
import com.musicd.sharecard.discover.PlayHistory
import com.musicd.sharecard.http.HttpServer
import com.musicd.sharecard.lms.LmsClient
import com.musicd.sharecard.lms.LmsQueue
import com.musicd.sharecard.lms.LmsSource
import com.musicd.sharecard.log.EventLog
import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.Metadata
import com.musicd.sharecard.meta.QobuzAlbum
import com.musicd.sharecard.meta.ServicesHere
import com.musicd.sharecard.meta.Similar
import com.musicd.sharecard.meta.Updater
import com.musicd.sharecard.meta.metadataHttpClient
import com.musicd.sharecard.roon.RoonBrowse
import com.musicd.sharecard.roon.RoonClient
import com.musicd.sharecard.roon.RoonSource
import com.musicd.sharecard.roon.TokenStore
import com.musicd.sharecard.settings.SettingsStore
import com.musicd.sharecard.sonos.Household
import com.musicd.sharecard.sonos.SoapClient
import com.musicd.sharecard.sonos.SonosPlayer
import com.musicd.sharecard.sonos.SonosSource
import com.musicd.sharecard.sonos.soapHttpClient
import com.musicd.sharecard.source.KnownAddresses
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.spotify.Spotify
import com.musicd.sharecard.spotify.SpotifySource
import com.musicd.sharecard.spotify.SpotifyStore
import com.musicd.sharecard.upnp.UpnpSource
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * The whole app, assembled.
 *
 * Everything that is not Android is in this module, where it can be tested. Whatever
 * a default leaves out is a thing only the Android shell has; without it the app
 * remembers nothing and says it cannot see this device's own music.
 */
class ShareCardApp(
    assets: Assets,
    /** Player addresses to try before searching, for a network that drops multicast. */
    seedHosts: List<String> = emptyList(),
    port: Int = DEFAULT_PORT,
    bindAddress: String = HttpServer.ANY,
    val version: String = "dev",
    /** What only the shell knows and the report should show, such as the last crash. */
    hostNotes: () -> List<String> = { emptyList() },
    /** Roon's pairing token. No route can reach it. */
    tokenStore: TokenStore = TokenStore.NONE,
    roonMulticastLock: RoonClient.MulticastLock = RoonClient.MulticastLock.NONE,
    /** Only for a test, which must not search the network it happens to run on. */
    sourcesOverride: Sources? = null,
    /** What another device changes settings with. Empty means that none may. */
    private val pin: () -> String = { "" },
    /** Null where an APK cannot be installed, and then no update is offered. */
    updateInstaller: UpdateInstaller? = null,
    cacheStore: CacheStore = CacheStore.NONE,
    settingsStore: SettingsStore = SettingsStore.inMemory(),
    history: PlayHistory = PlayHistory.inMemory(),
    /** The default says it cannot see, rather than saying nothing. */
    deviceAudio: DeviceAudio = DeviceAudio(),
    /** The log on disk that a saved diagnostics file carries. */
    events: EventLog? = null,
    spotifyStore: SpotifyStore = SpotifyStore.inMemory(),
    /** Where what is saved at Spotify is written down. */
    libraryDir: File? = null,
    /** Tells when this phone's music moves to another song. */
    songWatch: SongWatch = SongWatch.NONE,
    /** Tells when a music app is turned up or down. */
    volumeWatch: VolumeWatch = VolumeWatch.NONE,
    /** Whether Android has an app, by its package name. */
    isInstalled: (String) -> Boolean = { false }
) {

    /** Where an update is downloaded to, and how it is handed to Android. */
    class UpdateInstaller(val downloadDir: File, val install: (File) -> Unit)

    private val agent = userAgent(version)
    private val soap = SoapClient(soapHttpClient())
    private val metaHttp = metadataHttpClient()

    val household = Household(
        playerAt = { ip -> SonosPlayer(ip, soap) }, seedHosts = seedHosts,
        known = KnownAddresses(cacheStore, SonosSource.NAME)
    )

    val roon = RoonClient(
        store = tokenStore,
        extension = RoonClient.ExtensionInfo(
            id = "com.musicd.sharecard",
            displayName = "MusicD Share Card",
            version = version,
            publisher = "Music Duck",
            email = "noreply@example.com",
            website = "https://github.com/meltface-80/MusicD-Share-Card"
        ),
        multicastLock = roonMulticastLock
    )

    /** One of each, shared with the queue, so that one search finds the server for both. */
    private val lmsClient = LmsClient(soapHttpClient())
    private val lms =
        LmsSource(lmsClient, hosts = { seedHosts }, known = KnownAddresses(cacheStore, "Lyrion"))

    private val metadata = Metadata(metaHttp, agent, cacheStore)

    /** What it finds for the library is kept with that, so its own shelf lives as long as the app does. */
    private val spotify = Spotify(
        metaHttp, spotifyStore, { "$rootUrl/spotify" }, songWatch, volumeWatch,
        libraryGenres = GenreLookup(metadata::askMusicBrainz), libraryDir = libraryDir
    )

    /**
     * The order settles which answer to believe when two are equally good. Roon and
     * Lyrion own the library, and a speaker sees only the stream they send it. This
     * phone is last: when the house is playing as well, the house is what is meant.
     */
    val sources = sourcesOverride ?: Sources(
        listOf(
            RoonSource(roon),
            lms,
            SonosSource(household),
            UpnpSource(soap, metaHttp, KnownAddresses(cacheStore, "UPnP")),
            SpotifySource(spotify, KnownAddresses(cacheStore, SpotifySource.NAME)) {
                settingsStore.read().anyZoneOf(SpotifySource.NAME)
            },
            DeviceSource(deviceAudio) { settingsStore.read().zoneEnabled(DeviceSource.ZONE_ID) }
        )
    )

    val updater: Updater? = updateInstaller?.let {
        Updater(metaHttp, version, UPDATE_MANIFEST_URL, it.downloadDir, it.install, NEWEST_COMMIT_URL)
    }

    /** Shared with Discover, so an act looked up for one is already known to the other. */
    private val similar = Similar(metaHttp, agent, store = cacheStore)
    private val genres = GenreLookup(metadata::askMusicBrainz, cacheStore)
    private val alike = Alike(similar, genres, cacheStore)
    private val editorial = Editorial(metaHttp, agent)

    private val services = ServicesHere(isInstalled)

    private val api = CardApi(
        sources = sources,
        metadata = metadata,
        // Told which players exist, so a picture is fetched only from one of them.
        art = ArtProxy(metaHttp) { sources.artHosts() },
        assets = assets,
        version = version,
        hostNotes = { hostNotes() + services.notes() },
        pin = pin,
        updater = updater,
        services = services,
        qobuz = QobuzAlbum(metaHttp, agent, cacheStore),
        similar = similar,
        alike = alike,
        settingsStore = settingsStore,
        roonBrowse = RoonBrowse { roon.browseSocket() },
        lmsQueue = LmsQueue(lmsClient) { lms.serverBase() },
        deviceAudio = deviceAudio,
        songWatch = songWatch,
        history = history,
        newMusic = NewMusic(
            metaHttp, agent, history, editorial,
            similar = similar, genres = genres, alike = alike,
            facts = { metadata.record(it.album, it.artist) }, store = cacheStore
        ),
        editorial = editorial,
        events = events,
        spotify = spotify
    )

    private val server = HttpServer(api, port, bindAddress)

    /** What the app's own window loads. Always this device's own address. */
    val rootUrl: String get() = server.rootUrl

    val port: Int get() = server.port

    fun start() {
        // Made now if there is none yet, so that showing it writes nothing.
        pin()
        sources.start()
        server.start()
        spotify.start()
        Log.i(TAG, "serving on $rootUrl (and ${lanUrls().joinToString()})")
    }

    fun stop() {
        server.stop()
        spotify.stop()
        sources.stop()
        Log.i(TAG, "stopped")
    }

    /** The addresses another device in the house can open the page at. */
    fun lanUrls(): List<String> = lanAddresses().map { "http://$it:${server.port}" }

    private fun lanAddresses(): List<String> = try {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.asSequence() }
            .filterIsInstance<Inet4Address>()
            .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
            .mapNotNull { it.hostAddress }
            .distinct()
            .toList()
    } catch (e: Exception) {
        Log.w(TAG, "could not read this device's addresses: ${e.message}")
        emptyList()
    }

    companion object {
        private const val TAG = "App"

        /**
         * People type this into other devices and keep it on their Home Screens, so it
         * does not move. If it is taken, [HttpServer] uses any free one.
         */
        const val DEFAULT_PORT = 8748

        /** Written beside the APK on the default branch, which is where updates come from. */
        const val UPDATE_MANIFEST_URL =
            "https://raw.githubusercontent.com/meltface-80/MusicD-Share-Card/main/dist/latest.json"

        const val NEWEST_COMMIT_URL = "https://api.github.com/repos/meltface-80/MusicD-Share-Card/commits/main"

        /** MusicBrainz blocks a client that does not say who it is. */
        fun userAgent(version: String): String =
            "MusicDShareCard/$version ( https://github.com/meltface-80/MusicD-Share-Card )"
    }
}
