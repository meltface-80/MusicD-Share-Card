package com.musicd.sharecard.spotify

import com.musicd.sharecard.Log
import com.musicd.sharecard.device.SongWatch
import com.musicd.sharecard.device.VolumeWatch
import com.musicd.sharecard.discover.GenreLookup
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The person's own Spotify: signing in, adding a record to what it is playing, and its buttons. */
class Spotify(
    http: OkHttpClient,
    private val store: SpotifyStore,
    /** The address on this phone that Spotify sends the browser back to. */
    val returnTo: () -> String,
    songs: SongWatch = SongWatch.NONE,
    volume: VolumeWatch = VolumeWatch.NONE,
    /** Tells what kind of music somebody's own albums are. By default nobody is asked. */
    libraryGenres: GenreLookup = GenreLookup({ null }),
    /** Where the library is written down, or null to keep it in memory. */
    libraryDir: File? = null,
    accounts: String = "https://accounts.spotify.com",
    api: String = "https://api.spotify.com/v1",
    pause: (Long) -> Unit = Thread::sleep,
    clock: () -> Long = System::currentTimeMillis
) {

    private val signIn = SpotifySignIn(http, store, returnTo, accounts)
    private val traffic = SpotifyTraffic(clock)
    private val web = SpotifyApi(http, signIn, api, traffic = traffic, pause = pause)

    /** For the card, which does not wait long for anybody. */
    private val quick = SpotifyApi(
        http.newBuilder().callTimeout(CARD_S, TimeUnit.SECONDS).build(), signIn, api, patienceS = 0, traffic
    )
    internal val player = SpotifyPlayer(quick, clock)

    internal val loudness = Loudness(volume, player)

    /** When the page looks without anybody having pressed anything. */
    internal val ownLooks = OwnLooks(traffic, clock)

    internal val library = Library(
        SpotifyLibrary(web, quick, signIn), SpotifySearch(web, clock), libraryGenres, libraryDir, pause = pause
    )

    private val albums = SpotifyAlbums(web)

    /** What the buttons under the card press. */
    internal val remote = SpotifyRemote(web, player, store, pause)

    private val waiting = Waiting(store)
    private val lineUp = SpotifyLineUp(web, store, System::currentTimeMillis)
    private val queue = SpotifyQueue(web, albums, store, waiting, lineUp, ::listen)

    /** The songs of whatever can be played. */
    internal val lists = SpotifyLists(web, albums)

    /** The songs that are to come, and changing them. */
    internal val upNext = SpotifyUpNext(web, player, lists, remote, waiting, lineUp)
    private val lastSong = LastSong(songs, waiting, ::later, queue::songStarted)

    private val timer = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "sharecard-spotify").apply { isDaemon = true }
    }

    private fun listen(): Boolean = lastSong.listen()

    /** Throwable, because a timer that throws once runs nothing ever again. */
    private fun later(afterMs: Long, what: () -> Unit) {
        timer.schedule({
            try {
                what()
            } catch (t: Throwable) {
                Log.w("Spotify", "could not follow the songs: $t")
            }
        }, afterMs, TimeUnit.MILLISECONDS)
    }

    fun start() = lastSong.start()

    fun stop() {
        lastSong.stop()
        timer.shutdownNow()
    }

    val connected: Boolean get() = signIn.connected

    internal val state: SpotifyState get() = store.read().freshAt(System.currentTimeMillis())

    internal fun beginSignIn(clientId: String): String {
        // What another Client ID was given cannot be used with this one.
        store.change { if (it.clientId == clientId) it else SpotifyState(clientId, addWhen = it.addWhen) }
        return signIn.begin()
    }

    internal fun finishSignIn(code: String, state: String) = signIn.finish(code, state)

    internal fun disconnect() {
        signIn.disconnect()
        library.forget()
        lastSong.stop()
    }

    internal fun choose(addWhen: AddWhen) {
        store.change { it.copy(addWhen = addWhen) }
    }

    internal fun forgetWaiting() {
        waiting.clear()
        lastSong.stop()
    }

    internal fun add(album: String, artist: String, uri: String? = null): SpotifyQueue.Outcome =
        queue.add(album, artist, uri)

    /** Where Spotify keeps this record. Refused when it has none of that name by that act. */
    internal fun addressOf(album: String, artist: String): String = albums.addressOf(album, artist)
        ?: throw SpotifyRefused("Spotify does not have \"$album\" by $artist.")

    internal fun attempts(): List<String> =
        queue.attempts() + upNext.attempts() + remote.attempts() + library.attempts() +
            loudness.attempts() + traffic.report() + ownLooks.report()

    private companion object {
        const val CARD_S = 4L
    }
}
