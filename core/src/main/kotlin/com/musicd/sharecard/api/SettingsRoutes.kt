package com.musicd.sharecard.api

import com.musicd.sharecard.Log
import com.musicd.sharecard.bool
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.meta.Reviews
import com.musicd.sharecard.meta.StreamingLinks
import com.musicd.sharecard.settings.Settings
import com.musicd.sharecard.settings.SettingsStore
import com.musicd.sharecard.source.Sources
import org.json.JSONArray
import org.json.JSONObject

/** What the household has switched on, and what a device needs to change it. */
internal class SettingsRoutes(
    private val store: SettingsStore,
    private val sources: Sources,
    private val pin: () -> String,
    private val access: Access,
    private val version: String
) {

    /**
     * Rooms are listed only for `zones=1`. Listing them can wait on a discovery
     * sweep, which the Services and Reviews screens have no use for.
     */
    fun read(request: Request): Response = everything(withZones = request.param("zones") == "1")

    /**
     * Turns things on and off. The body names only what changed, so two people
     * with the page open cannot undo each other's choices.
     */
    fun write(request: Request): Response {
        val body = Json.body(request)
        var settings = store.read()
        body.optJSONObject("services")?.let { services ->
            for (id in services.keys()) settings = settings.withService(id, services.bool(id))
        }
        body.optJSONObject("zones")?.let { zones ->
            for (id in zones.keys()) settings = settings.withZone(id, zones.bool(id))
        }
        body.optJSONObject("reviews")?.let { reviews ->
            for (id in reviews.keys()) {
                // Only names this version knows, or the file would hold a source
                // that nothing can draw or switch off again.
                if (id in Reviews.IDS) settings = settings.withReview(id, reviews.bool(id))
            }
        }
        store.write(settings)
        Log.i(API_TAG, "settings changed: $body")
        // Without the rooms: flipping a switch must not start a discovery sweep.
        return everything(withZones = false)
    }

    /** The PIN is served to the device's own screen and never to the LAN. */
    fun setup(request: Request): Response {
        val onDevice = access.isLoopback(request.remoteAddress)
        return Json.obj(
            JSONObject()
                .put("onDevice", onDevice)
                .put("mayConfigure", access.mayConfigure(request))
                .put("pin", if (onDevice) pin() else JSONObject.NULL)
                .put("version", version)
        )
    }

    private fun everything(withZones: Boolean): Response {
        val settings = store.read()
        return Json.obj(
            JSONObject()
                .put("services", services(settings))
                .put("zones", if (withZones) rooms(settings) else JSONArray())
                .put("reviews", reviews(settings))
                // So the screen can say "nothing is switched on yet" instead of
                // drawing what looks like a failed search.
                .put("anyZoneEnabled", !settings.noZonesChosen)
        )
    }

    private fun services(settings: Settings) = JSONArray(
        StreamingLinks.services().map {
            JSONObject()
                .put("id", it.service)
                .put("name", it.name)
                .put("enabled", settings.serviceEnabled(it.service))
        }
    )

    /**
     * [Sources.allZones], because a room that is off must be here to switch on, and once the house
     * has been searched, because somebody looks here for a room that is missing.
     */
    private fun rooms(settings: Settings): JSONArray {
        sources.search.finish()
        val zones = runCatching { sources.allZones() }
            .onFailure { Log.w(API_TAG, "could not list zones for settings: ${it.message}") }
            .getOrDefault(emptyList())
        return JSONArray(
            zones.map { zoneJson(it).put("enabled", settings.zoneEnabled(it.id)) }
        )
    }

    private fun reviews(settings: Settings) = JSONArray(
        Reviews.ALL.map {
            JSONObject()
                .put("id", it.id)
                .put("name", it.name)
                // The page groups on this: about the record, or about the artist.
                .put("kind", it.kind.name.lowercase())
                .put("enabled", settings.reviewEnabled(it.id))
        }
    )
}
