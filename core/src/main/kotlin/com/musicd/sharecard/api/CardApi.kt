package com.musicd.sharecard.api

import com.musicd.sharecard.Log
import com.musicd.sharecard.describe
import com.musicd.sharecard.device.DeviceAudio
import com.musicd.sharecard.device.PhoneMusic
import com.musicd.sharecard.device.SongWatch
import com.musicd.sharecard.discover.Alike
import com.musicd.sharecard.discover.Editorial
import com.musicd.sharecard.discover.NewMusic
import com.musicd.sharecard.discover.PlayHistory
import com.musicd.sharecard.http.HttpServer
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.lms.LmsQueue
import com.musicd.sharecard.log.EventLog
import com.musicd.sharecard.meta.Metadata
import com.musicd.sharecard.meta.QobuzAlbum
import com.musicd.sharecard.meta.ServicesHere
import com.musicd.sharecard.meta.Similar
import com.musicd.sharecard.meta.Updater
import com.musicd.sharecard.roon.RoonBrowse
import com.musicd.sharecard.settings.SettingsStore
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.spotify.Spotify
import org.json.JSONObject

/** One tag for every route, so the log can be filtered on the API. */
internal const val API_TAG = "CardApi"

/** How one path answers. */
internal typealias Route = (Request) -> Response

/**
 * Every route this app serves.
 *
 * To add one, add a line to [routes]. [read] makes it open to the whole LAN and
 * GET only; [write] makes it POST only and puts it behind the PIN. What a route
 * does lives in the file for its group.
 */
class CardApi(
    private val sources: Sources,
    private val metadata: Metadata,
    private val art: ArtProxy,
    assets: Assets,
    private val version: String,
    private val hostNotes: () -> List<String> = { emptyList() },
    /** What another device changes settings with. Empty means that none may. */
    pin: () -> String = { "" },
    /** Null where this host cannot install an APK. */
    private val updater: Updater? = null,
    /** The music apps on this phone. */
    services: ServicesHere = ServicesHere { false },
    qobuz: QobuzAlbum? = null,
    /** Null where suggestions are switched off. */
    private val similar: Similar? = null,
    private val alike: Alike? = null,
    settingsStore: SettingsStore = SettingsStore.inMemory(),
    /** Null where Roon is not in play. */
    private val roonBrowse: RoonBrowse? = null,
    /** Null where no Lyrion server is configured. */
    private val lmsQueue: LmsQueue? = null,
    /** For the report only: the card reads the same sessions as a room. */
    private val deviceAudio: DeviceAudio? = null,
    /** Tells when this phone moves on to another song. */
    songWatch: SongWatch = SongWatch.NONE,
    /** What a card has been drawn for, which Discover is based on. */
    history: PlayHistory = PlayHistory.inMemory(),
    private val newMusic: NewMusic? = null,
    private val editorial: Editorial? = null,
    /** Null where no log is kept on disk. */
    events: EventLog? = null,
    /** Null where there is no phone to sign in on. */
    private val spotify: Spotify? = null
) : HttpServer.Handler {

    private val access = Access(pin)
    private val queue = QueueRoutes(roonBrowse, lmsQueue, spotify, access)
    private val card = CardRoutes(sources, settingsStore, queue, history, access, PhoneMusic(songWatch))
    private val lookups = LookupRoutes(metadata, qobuz, alike, settingsStore, services, queue)
    private val discover = DiscoverRoutes(newMusic)
    private val settings = SettingsRoutes(settingsStore, sources, services, pin, access, version)
    private val account = SpotifyRoutes(spotify, access)
    private val library = LibraryRoutes(spotify, access)
    private val songs = SongRoutes(spotify, access)
    private val player = PlayerRoutes(spotify, sources, card, access)
    private val upNext = UpNextRoutes(spotify, player, access)
    private val update = UpdateRoutes(updater, version, access)
    private val pictures = ArtRoute(art)
    private val page = PageFiles(assets)
    private val log = LogRoutes(diagnostics(), events, version, access)

    private val routes: Map<String, Route> = mapOf(
        "/api/health" to read { health() },
        "/api/zones" to read(card::zones),
        "/api/now-playing" to read(card::nowPlaying),
        "/api/changes" to read(card::changes),
        "/api/art" to read(pictures::picture),
        "/api/extras" to read(lookups::extras),
        "/api/qobuz" to read(lookups::qobuzLink),
        "/api/similar" to read(lookups::similarActs),
        "/api/new" to read(discover::newMusicRoute),
        "/api/genres" to read { discover.genresRoute() },
        "/api/queue" to write(change = queue::add),
        "/api/spotify" to readOrWrite(account::read, account::change),
        "/api/spotify/sign-in" to write(change = account::signIn),
        "/api/spotify/signed-in" to write(change = account::signedIn),
        "/api/spotify/player" to readOrWrite(player::read, player::press),
        "/api/spotify/volume" to read(player::volume),
        "/api/spotify/queue" to readOrWrite(upNext::read, upNext::change),
        "/api/spotify/go-to" to write(change = upNext::goTo),
        "/api/spotify/devices" to readOrWrite(player::devices, player::move),
        "/api/spotify/play" to write(change = player::start),
        "/api/spotify/library" to read(library::read),
        "/api/spotify/library/genres" to read(library::genres),
        "/api/spotify/home" to read(library::home),
        "/api/spotify/songs" to read(songs::read),
        "/api/spotify/search" to read(library::search),
        "/api/spotify/played" to read(library::played),
        "/api/spotify/save" to write(change = library::save),
        "/api/setup" to read(settings::setup),
        "/api/settings" to readOrWrite(settings::read, settings::write),
        "/api/update/status" to read(update::status),
        "/api/update/check" to update.ifSupported(write(POST_ONLY, update::check)),
        "/api/update/apply" to update.ifSupported(write(POST_ONLY, update::install)),
        "/api/debug" to read { log.report() },
        "/api/log" to readOrWrite(log::save, log::note)
    )

    init {
        // Asked every time rather than copied once, so that switching a room on
        // takes effect without a restart. The store answers from memory.
        sources.zoneFilter = { id -> settingsStore.read().zoneEnabled(id) }
    }

    override fun handle(request: Request): Response {
        if (request.method !in ALLOWED_METHODS) return Json.error(405, NOT_USED)
        return try {
            routeFor(request.path)(request)
        } catch (e: Throwable) {
            // Throwable: a class that will not initialise is an Error, and one
            // failed request must not end the process.
            Log.w(API_TAG, "${request.path} threw: $e", e)
            Json.error(500, describe(e))
        }
    }

    /** Anything that is not a route is a file of the page. */
    private fun routeFor(path: String): Route = routes[path] ?: read(page::serve)

    /** Changes nothing, so it is open to the LAN. Anything but a GET is refused. */
    private fun read(answer: Route): Route = { request ->
        if (request.method in READ_METHODS) answer(request)
        else Json.error(405, "That route only answers GET.")
    }

    /**
     * The gate every change goes through. POST only, because a GET that changes
     * something can be fired by a link prefetch, and then the PIN.
     */
    private fun write(wrongMethod: String = NOT_USED, change: Route): Route = { request ->
        if (request.method != "POST") Json.error(405, wrongMethod)
        else access.guard(request) { change(request) }
    }

    private fun readOrWrite(answer: Route, change: Route): Route {
        val changing = write(change = change)
        return { request ->
            if (request.method in READ_METHODS) answer(request) else changing(request)
        }
    }

    /** Is the server up. Must not touch the network: this is a liveness check. */
    private fun health(): Response = Json.obj(
        JSONObject().put("ok", true).put("version", version)
    )

    /** Where several lookups share a section, each line says which one it was. */
    private fun diagnostics() = Diagnostics(
        sources,
        hostNotes = hostNotes,
        reviewNotes = { metadata.attempts() },
        similarNotes = { similar?.attempts().orEmpty() + alike?.attempts().orEmpty() },
        artNotes = art::attempts,
        queueNotes = {
            roonBrowse?.attempts().orEmpty().map { "Roon: $it" } +
                lmsQueue?.attempts().orEmpty().map { "Lyrion: $it" } +
                spotify?.attempts().orEmpty().map { "Spotify: $it" }
        },
        newMusicNotes = { newMusic?.attempts().orEmpty() + editorial?.attempts().orEmpty() },
        deviceNotes = { deviceAudio?.diagnostics().orEmpty() },
        updateNotes = { updater?.diagnostics().orEmpty() }
    )

    private companion object {
        val ALLOWED_METHODS = setOf("GET", "HEAD", "POST")
        val READ_METHODS = setOf("GET", "HEAD")

        const val NOT_USED = "That method is not used here."
        const val POST_ONLY = "That route only answers POST."
    }
}
