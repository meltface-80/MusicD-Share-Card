package com.musicd.sharecard.api

import com.musicd.sharecard.device.DeviceSource
import com.musicd.sharecard.discover.Alike
import com.musicd.sharecard.api.Json.putOrNull
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.meta.Metadata
import com.musicd.sharecard.meta.Pitchfork
import com.musicd.sharecard.meta.QobuzAlbum
import com.musicd.sharecard.meta.Reviews
import com.musicd.sharecard.meta.StreamingLinks
import com.musicd.sharecard.settings.Settings
import com.musicd.sharecard.settings.SettingsStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the internet says about a record. None of it is allowed to hold a card
 * back, so each slow lookup is its own route, and `fast=1` answers from the caches
 * without opening a socket.
 */
internal class LookupRoutes(
    private val metadata: Metadata,
    private val pitchfork: Pitchfork,
    private val qobuz: QobuzAlbum?,
    private val alike: Alike?,
    private val settingsStore: SettingsStore,
    private val queue: QueueRoutes
) {

    /**
     * The release date, the blurb, the score and the links for one record.
     *
     * A source that is switched off is not asked. The metadata lookup runs even
     * without Wikipedia, because the release date comes with it.
     */
    fun extras(request: Request): Response {
        val album = request.param("album").orEmpty()
        val artist = request.param("artist").orEmpty()
        if (album.isEmpty()) return Json.error(400, "No album named.")
        val fast = request.param("fast") == "1"

        val chosen = settingsStore.read()
        val extras = if (fast) metadata.cachedExtras(album, artist)
        else metadata.extras(album, artist)
        val bio = extras?.album?.takeIf { chosen.reviewEnabled(Reviews.WIKIPEDIA) }
        val review = when {
            !chosen.reviewEnabled(Reviews.PITCHFORK) -> null
            fast -> pitchfork.cachedReviewFor(album, artist)
            else -> pitchfork.reviewFor(album, artist)
        }

        val links = StreamingLinks.forAlbum(artist, album)
        // The services this device opens records in. Not filtered by the
        // Services screen, which is about the chips under every card.
        val preferred = request.param("service").orEmpty().split(",").mapNotNull { wanted ->
            links.firstOrNull { it.service == wanted }
        }

        return Json.obj(
            JSONObject()
                .putOrNull("release", extras?.released)
                .putOrNull("bio", bio?.description)
                .putOrNull("bioSource", bio?.source)
                .putOrNull("bioUrl", bio?.url)
                .putOrNull("genre", extras?.genre)
                .put("reading", reading(chosen, artist, album, extras?.artist?.url))
                .put("score", review?.score ?: JSONObject.NULL)
                .put("isBestNewMusic", review?.isBestNewMusic ?: false)
                .putOrNull("reviewUrl", review?.url)
                .put(
                    "links",
                    JSONArray(links.filter { chosen.serviceEnabled(it.service) }.map(::linkJson))
                )
                .put("preferred", JSONArray(preferred.map {
                    linkJson(it).putOrNull("queue", queueFor(it.service, request))
                }))
                .put("whole", !fast || nothingLeftToAsk(chosen, extras, album, artist))
        )
    }

    /**
     * Whether asking again without `fast` could add anything. A source switched on
     * after this record was remembered has not been asked about it yet.
     */
    private fun nothingLeftToAsk(
        chosen: Settings,
        extras: Metadata.AlbumExtras?,
        album: String,
        artist: String
    ): Boolean = extras != null &&
        (!chosen.reviewEnabled(Reviews.PITCHFORK) || pitchfork.hasLookedUp(album, artist))

    /**
     * The chips that are only a link, so they cost no lookup. A label is always a
     * constant from [Reviews] and never built from the record: the row gives each
     * chip a quarter of a phone's width.
     */
    private fun reading(
        chosen: Settings,
        artist: String,
        album: String,
        artistArticle: String?
    ): JSONArray {
        val reading = JSONArray()
        fun chip(id: String, url: String?) {
            val name = Reviews.chip(id) ?: return
            url?.let { reading.put(JSONObject().put("name", name).put("url", it)) }
        }
        if (chosen.reviewEnabled(Reviews.ALLMUSIC)) {
            chip(Reviews.ALLMUSIC, Reviews.albumUrl(artist, album))
        }
        if (chosen.reviewEnabled(Reviews.WIKIPEDIA_ARTIST)) {
            chip(Reviews.WIKIPEDIA_ARTIST, artistArticle)
        }
        if (chosen.reviewEnabled(Reviews.ALLMUSIC_ARTIST)) {
            chip(Reviews.ALLMUSIC_ARTIST, Reviews.artistUrl(artist))
        }
        return reading
    }

    /** Where a tap adds the record instead of opening the service, or null where it only opens it. */
    private fun queueFor(service: String?, request: Request): String? =
        if (service == DeviceSource.SPOTIFY) queue.spotifyZone(request) else null

    private fun linkJson(link: StreamingLinks.Link): JSONObject = JSONObject()
        .put("service", link.service)
        .put("name", link.name)
        .put("url", link.url)

    /**
     * The album's own page on Qobuz, the only link that opens the Qobuz app. It
     * reads a page behind a rate gate, so it is not looked up while Qobuz is off,
     * unless `picked=1` says this device chose it to open one record in.
     */
    fun qobuzLink(request: Request): Response {
        val album = request.param("album").orEmpty()
        val artist = request.param("artist").orEmpty()
        if (album.isEmpty()) return Json.error(400, "No album named.")
        val wanted = request.param("picked") == "1" ||
            settingsStore.read().serviceEnabled("qobuz")
        val url = qobuz?.takeIf { wanted }?.let {
            if (request.param("fast") == "1") it.cachedDeepLink(artist, album)
            else it.deepLink(artist, album)
        }
        return Json.obj(JSONObject().putOrNull("url", url))
    }

    /**
     * Three records like this one, each by another act. The artist's own id is a
     * by-product of this record's metadata, so that is looked up first.
     */
    fun similarActs(request: Request): Response {
        val artist = request.param("artist").orEmpty()
        val album = request.param("album").orEmpty()
        if (artist.isEmpty()) return Json.error(400, "No artist named.")
        val lookup = alike ?: return Json.obj(JSONObject().put("acts", JSONArray()))

        val service = request.param("service").orEmpty()
        val reviewed = settingsStore.read().reviewEnabled(Reviews.ALLMUSIC)
        val fast = request.param("fast") == "1"
        val records = if (fast) lookup.cached(album, artist)
        else lookup.oneEach(album, artist, metadata.extras(album, artist).artistMbid)

        return Json.obj(
            JSONObject()
                .put("cached", fast)
                .put("acts", JSONArray(records.orEmpty().take(Alike.SHOWN).map {
                    val link = linkFor(it.artist, it.album, service)
                    suggestion(it, link, reviewed).putOrNull("queue", queueFor(link?.service, request))
                }))
        )
    }

    /** Its review is AllMusic's, the one link that can be built without a lookup. */
    private fun suggestion(record: Alike.Record, link: StreamingLinks.Link?, reviewed: Boolean) = JSONObject()
        .put("name", record.artist)
        .putOrNull("album", record.album)
        .put("year", record.year ?: JSONObject.NULL)
        .putOrNull("url", link?.url)
        .putOrNull(
            "review",
            record.album?.takeIf { reviewed }?.let { Reviews.albumUrl(record.artist, it) }
        )
        .put("reviewName", Reviews.chip(Reviews.ALLMUSIC).orEmpty())

    /**
     * A search on the service the page asked for, or on the first one when it named
     * none this app knows. An act with no record named is searched for by name.
     */
    private fun linkFor(act: String, album: String?, service: String): StreamingLinks.Link? {
        val links = StreamingLinks.forAlbum(act, album ?: act)
        return links.firstOrNull { it.service == service } ?: links.firstOrNull()
    }
}
