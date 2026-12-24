package com.musicd.sharecard.api

import com.musicd.sharecard.Log
import com.musicd.sharecard.sonos.SonosScan
import com.musicd.sharecard.sonos.Ssdp
import com.musicd.sharecard.source.Sources
import org.json.JSONObject

/**
 * Everything needed to say why the app cannot see the household, or drew the wrong
 * card. The device is usually in another room with nothing attached to it, so this
 * report, read off its screen, is the bug report.
 *
 * It runs the whole discovery chain on demand, slowly, and caches none of it.
 *
 * Every key here must also be drawn by the page.
 */
class Diagnostics(
    private val sources: Sources,
    /** What the Android shell knows: chiefly the last recorded crash. */
    private val hostNotes: () -> List<String> = { emptyList() },
    /** The last album lookups: date, blurb and score. */
    private val reviewNotes: () -> List<String> = { emptyList() },
    /** The last similar-artist lookups. */
    private val similarNotes: () -> List<String> = { emptyList() },
    /** The last covers fetched, and what became of each. */
    private val artNotes: () -> List<String> = { emptyList() },
    /** The last attempts to queue a suggestion. */
    private val queueNotes: () -> List<String> = { emptyList() },
    /** The last looks for new music. */
    private val newMusicNotes: () -> List<String> = { emptyList() },
    /** What the device itself is playing, as its media sessions tell it. */
    private val deviceNotes: () -> List<String> = { emptyList() },
    /** What the last update check or install did. */
    private val updateNotes: () -> List<String> = { emptyList() },
    private val searchBySsdp: () -> Ssdp.Result = { Ssdp.sweep() },
    private val searchSubnet: () -> SonosScan.Result = { SonosScan.scan() }
) {

    fun run(): JSONObject {
        val report = JSONObject()

        // First, because a crash explains more than anything below it.
        val app = noted(hostNotes)
        if (app.isNotEmpty()) report.put("app", Json.strings(app))
        val reviews = noted(reviewNotes)
        if (reviews.isNotEmpty()) report.put("reviews", Json.strings(reviews))
        val similar = noted(similarNotes)
        if (similar.isNotEmpty()) report.put("similar", Json.strings(similar))
        val art = noted(artNotes)
        if (art.isNotEmpty()) report.put("art", Json.strings(art))
        val queue = noted(queueNotes)
        if (queue.isNotEmpty()) report.put("queue", Json.strings(queue))
        val discover = noted(newMusicNotes)
        if (discover.isNotEmpty()) report.put("discover", Json.strings(discover))
        val device = noted(deviceNotes)
        if (device.isNotEmpty()) report.put("device", Json.strings(device))
        val update = noted(updateNotes)
        if (update.isNotEmpty()) report.put("update", Json.strings(update))

        // The networks this device is on. None at all is the whole answer.
        val subnets = runCatching { SonosScan.localSubnets() }.getOrDefault(emptyList())
        report.put(
            "interfaces",
            Json.strings(subnets.map { it.describe() + " (${it.addresses().size} scannable)" })
        )

        val sweep = runCatching(searchBySsdp)
            .onFailure { Log.w(TAG, "diagnostic SSDP failed: ${it.message}", it) }
            .getOrNull()
        report.put(
            "ssdp",
            JSONObject()
                .put("hosts", Json.strings(sweep?.hosts.orEmpty()))
                .put("notes", Json.strings(sweep?.notes.orEmpty()))
        )

        // Run whatever multicast said: the question here is what can be reached.
        val scan = runCatching(searchSubnet)
            .onFailure { Log.w(TAG, "diagnostic scan failed: ${it.message}", it) }
            .getOrNull()
        report.put(
            "scan",
            JSONObject()
                .put("hosts", Json.strings(scan?.hosts.orEmpty()))
                .put("notes", Json.strings(scan?.notes.orEmpty()))
        )

        sources.refresh()
        report.put("sources", Json.strings(sources.diagnostics()))
        report.put("notices", Json.strings(sources.notices()))

        val zones = sources.zones()
        report.put(
            "zones",
            Json.array(
                zones.map { zone ->
                    // inZone, because nowPlaying would answer for an idle room
                    // with whatever another one is playing.
                    val playing = runCatching { sources.inZone(zone.id) }.getOrNull()
                    JSONObject()
                        .put("name", zone.name)
                        .put("source", zone.source)
                        .put("answered", playing != null)
                        .put("state", playing?.state?.name ?: "no answer")
                        .put("album", playing?.album.orEmpty())
                        .put("artist", playing?.artist.orEmpty())
                        .put("track", playing?.track.orEmpty())
                        .put("art", playing?.artUrl.orEmpty())
                }
            )
        )

        report.put("advice", advice(subnets, sweep, scan, zones.size))
        return report
    }

    private fun noted(notes: () -> List<String>): List<String> =
        runCatching(notes).getOrDefault(emptyList())

    /** The next thing to try. The first statement that is true is the likeliest cause. */
    private fun advice(
        subnets: List<SonosScan.Subnet>,
        sweep: Ssdp.Result?,
        scan: SonosScan.Result?,
        groupCount: Int
    ): String = when {
        groupCount > 0 ->
            "Players were found. If the card still says nothing is playing, the " +
                "zones below show what each room reported."
        subnets.isEmpty() ->
            "This device has no usable IPv4 network address. It is not on the " +
                "network the speakers are on — check wifi or ethernet."
        !scan?.hosts.isNullOrEmpty() || !sweep?.hosts.isNullOrEmpty() ->
            "Players were found and reached, but none would describe the " +
                "household. The exact reason each one gave is under “What the " +
                "players said” below — that is the thing to act on."
        sweep?.hosts.isNullOrEmpty() != false ->
            "Neither multicast nor a direct scan of this device's own subnet " +
                "found a player. The most likely cause is that this device is on " +
                "a different subnet or VLAN from the speakers — a guest network, " +
                "or a mesh system putting wifi and ethernet on separate ranges. " +
                "Put a speaker's IP address in hosts.txt to cross the gap."
        else ->
            "Multicast found a player but it would not answer. Check the address " +
                "below is really a Sonos device."
    }

    private companion object {
        const val TAG = "Diagnostics"
    }
}
