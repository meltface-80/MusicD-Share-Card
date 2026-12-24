package com.musicd.sharecard.api

import com.musicd.sharecard.discover.Alike
import com.musicd.sharecard.api.Json.putOrNull
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.meta.Metadata
import com.musicd.sharecard.meta.QobuzAlbum
import com.musicd.sharecard.meta.ServicesHere
import com.musicd.sharecard.meta.StreamingLinks
import com.musicd.sharecard.settings.SettingsStore
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * What the internet says about a record. None of it is allowed to hold a card
 * back, so each slow lookup is its own route, and `fast=1` answers from the caches
 * without opening a socket. With `soon=1` it answers after a moment with what has come
 * in by then, and the lookups go on.
 */
internal class LookupRoutes(
    private val metadata: Metadata,
    private val qobuz: QobuzAlbum?,
    private val alike: Alike?,
    private val settingsStore: SettingsStore,
    private val services: ServicesHere,
    private val queue: QueueRoutes
) {

    private val threads = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "sharecard-lookup").apply { isDaemon = true }
    }

    /**
     * The release date, the genre, the blurb and the links for one record.
     *
     * With the album reviews switched off nobody is asked for the blurb. Whatever is found is
     * kept, so the answer is read from there however long the finding took.
     */
    fun extras(request: Request): Response {
        val album = request.param("album").orEmpty()
        val artist = request.param("artist").orEmpty()
        if (album.isEmpty()) return Json.error(400, "No album named.")
        val patience = when {
            request.param("fast") == "1" -> 0
            request.param("soon") == "1" -> SOON_MS
            else -> LOOKING_MS
        }

        val chosen = settingsStore.read()
        if (patience > 0) lookUp(album, artist, chosen.albumReviews, patience)
        val extras = metadata.cachedExtras(album, artist, chosen.albumReviews)
        val bio = extras?.album

        val links = services.linksFor(artist, album)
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
                .put(
                    "links",
                    JSONArray(links.filter { chosen.serviceEnabled(it.service) }.map(::linkJson))
                )
                .put("preferred", JSONArray(preferred.map {
                    linkJson(it).putOrNull("queue", queueFor(it.service, request))
                }))
                .put("whole", patience == LOOKING_MS || extras?.whole == true)
        )
    }

    /** Waits no longer than [patience]. Late or failed, it is missing from the answer and nothing more. */
    private fun lookUp(album: String, artist: String, reviewed: Boolean, patience: Long) {
        val asked = threads.submit { metadata.extras(album, artist, reviewed) }
        runCatching { asked.get(patience, TimeUnit.MILLISECONDS) }
    }

    /** Where a tap adds the record instead of opening the service, or null where it only opens it. */
    private fun queueFor(service: String?, request: Request): String? =
        if (service == StreamingLinks.SPOTIFY) queue.spotifyZone(request) else null

    private fun linkJson(link: StreamingLinks.Link): JSONObject = JSONObject()
        .put("service", link.service)
        .put("name", link.name)
        .put("url", link.url)

    /**
     * The album's own page on Qobuz, the only link that opens the Qobuz app. It
     * reads a page behind a rate gate, so it is not looked up while Qobuz is off,
     * unless `picked=1` says this device chose it to open one record in, and never
     * without its app.
     */
    fun qobuzLink(request: Request): Response {
        val album = request.param("album").orEmpty()
        val artist = request.param("artist").orEmpty()
        if (album.isEmpty()) return Json.error(400, "No album named.")
        val chosen = request.param("picked") == "1" ||
            settingsStore.read().serviceEnabled(StreamingLinks.QOBUZ)
        val wanted = chosen && services.offers(StreamingLinks.QOBUZ)
        val url = qobuz?.takeIf { wanted }?.let {
            if (request.param("fast") == "1") it.cachedDeepLink(artist, album)
            else it.deepLink(artist, album)
        }
        return Json.obj(JSONObject().putOrNull("url", url))
    }

    /** Three records like this one, each by another act. */
    fun similarActs(request: Request): Response {
        val artist = request.param("artist").orEmpty()
        val album = request.param("album").orEmpty()
        if (artist.isEmpty()) return Json.error(400, "No artist named.")
        val lookup = alike ?: return Json.obj(JSONObject().put("acts", JSONArray()))

        val service = request.param("service").orEmpty()
        val fast = request.param("fast") == "1"
        val records = if (fast) lookup.cached(album, artist)
        else lookup.oneEach(album, artist) { metadata.record(album, artist) }

        return Json.obj(
            JSONObject()
                .put("cached", fast)
                .put("acts", JSONArray(records.orEmpty().take(Alike.SHOWN).map {
                    val link = linkFor(it.artist, it.album, service)
                    suggestion(it, link).putOrNull("queue", queueFor(link?.service, request))
                }))
        )
    }

    private fun suggestion(record: Alike.Record, link: StreamingLinks.Link?) = JSONObject()
        .put("name", record.artist)
        .putOrNull("album", record.album)
        .put("year", record.year ?: JSONObject.NULL)
        .putOrNull("url", link?.url)

    /**
     * A search on the service the page asked for, or on Spotify when it named none that
     * is here. An act with no record named is searched for by name.
     */
    private fun linkFor(act: String, album: String?, service: String): StreamingLinks.Link? {
        val links = services.linksFor(act, album ?: act)
        return links.firstOrNull { it.service == service }
            ?: links.firstOrNull { it.service == StreamingLinks.SPOTIFY }
    }

    private companion object {
        /** What a card may be kept waiting for the rest of its words. */
        const val SOON_MS = 1_000L

        /** Longer than any lookup takes, for one that never ends. */
        const val LOOKING_MS = 45_000L
    }
}
