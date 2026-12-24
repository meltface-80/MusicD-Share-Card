package com.musicd.sharecard.source

import com.musicd.sharecard.Log
import com.musicd.sharecard.library.Normalize
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.ExecutorService

/**
 * Every source, and the one answer the card needs from them.
 *
 * There are two questions. [inZone] asks about one room and is answered about that
 * room, silence included. [nowPlaying] asks what is on in the house, and takes the
 * best answer anywhere.
 *
 * [sources] are listed most knowledgeable first, and that order settles ties: when
 * Roon plays to a speaker, the speaker sees only a stream.
 *
 * Every answer comes from the devices known now. [HouseSearch] says when others are looked for.
 */
class Sources(private val sources: List<Source>) {

    /** The room the user chose, or null while the choice is "whatever's playing". */
    @Volatile
    var preferredZoneId: String? = null

    /**
     * Which rooms are switched on, by zone id. A property, because the answer
     * changes while the app runs.
     */
    @Volatile
    var zoneFilter: (String) -> Boolean = { true }

    val search = HouseSearch(sources)

    fun start() = sources.forEach { source ->
        runCatching { source.start() }
            .onFailure { Log.w(TAG, "${source.name} would not start: ${it.message}", it) }
    }

    fun stop() {
        sources.forEach { runCatching { it.stop() } }
        runCatching { asking.shutdownNow() }
        search.stop()
    }

    /** One thread per source, so that slow devices are waited for together. */
    private val asking: ExecutorService =
        Executors.newFixedThreadPool(sources.size.coerceAtLeast(1)) { runnable ->
            Thread(runnable, "sharecard-ask").apply { isDaemon = true }
        }

    /**
     * Runs one job per source and returns the answers in the order given, never in
     * the order they arrived, or wifi timing would settle ties. A job that throws
     * is left out.
     */
    private fun <T> eachSource(jobs: List<() -> T>): List<T> {
        if (jobs.size <= 1) return jobs.map { runCatching { it() }.getOrNull() }.filterNotNull()
        val futures = runCatching {
            asking.invokeAll(jobs.map { job -> Callable { job() } })
        }.getOrNull() ?: return jobs.mapNotNull { runCatching { it() }.getOrNull() }
        return futures.mapNotNull { future -> runCatching { future.get() }.getOrNull() }
    }

    /** The rooms that are switched on. Everything but Settings works from these. */
    fun zones(): List<ZoneRef> = allZones().filter { zoneFilter(it.id) }

    /** Every room every source can see, switched on or not. */
    fun allZones(): List<ZoneRef> {
        search.ready()
        return sources.flatMap { source ->
            runCatching { source.zones() }
                .onFailure { Log.w(TAG, "${source.name} would not list zones: ${it.message}") }
                .getOrDefault(emptyList())
        }
    }

    /** Every LAN host a source vouches for, for the art proxy. */
    fun artHosts(): Set<String> = sources.flatMapTo(HashSet()) {
        runCatching { it.artHosts() }.getOrDefault(emptyList())
    }

    fun diagnostics(): List<String> = sources.flatMap { source ->
        val lines = runCatching { source.diagnostics() }
            .getOrElse { listOf("threw: ${it.javaClass.simpleName}: ${it.message}") }
        listOf("${source.name}:") + lines.map { "  $it" }
    }

    /**
     * What the user has to do, from every source. With [offeringAccess] the page
     * shows a button for a source that [needsAccess], and that source's sentence is
     * left out as saying the same thing twice.
     */
    fun notices(offeringAccess: Boolean = false): List<String> = sources.mapNotNull { source ->
        runCatching {
            if (offeringAccess && source.needsAccess()) null else source.notice()
        }.getOrNull()
    }

    /**
     * What this device itself is playing, without asking the network anything. For
     * a caller that knows the person asking is holding the device: to anybody else
     * it is one more room.
     */
    fun here(): Playing? = ofThisDevice("this device") { it.here() }

    /**
     * What an app on this device is playing on something else, for the same caller. It is known
     * before any room has been asked, and the room is not: see [heardIn].
     */
    fun elsewhere(): Playing? = ofThisDevice("steered from this device") { it.elsewhere() }

    private fun ofThisDevice(what: String, ask: (Source) -> Playing?): Playing? {
        val playing = sources.firstNotNullOfOrNull { source ->
            runCatching { ask(source)?.plainlyNamed() }
                .onFailure { Log.w(TAG, "${source.name} would not answer for this device: ${it.message}") }
                .getOrNull()
        }
        val shown = playing?.takeIf { zoneFilter(it.zoneId) }
        Log.d(
            TAG, "$what: " + when {
                shown != null -> "${shown.artist} / ${shown.album}"
                playing != null -> "playing, but its room is switched off"
                else -> "nothing to draw a card from"
            }
        )
        return shown
    }

    /**
     * Is a missing permission the reason [zoneId] cannot answer? A named room is
     * only blocked by its own source; null asks about any of them.
     */
    fun needsAccess(zoneId: String? = null): Boolean = sources.any { source ->
        (zoneId == null || ZoneRef.sourceOf(zoneId).equals(source.name, ignoreCase = true)) &&
            runCatching { source.needsAccess() }.getOrDefault(false)
    }

    fun anyZones(): Boolean = zones().isNotEmpty()

    fun nowPlaying(preferId: String? = preferredZoneId): Playing? {
        search.ready()
        // Filtered here too, because the fast path below returns it as it is.
        val chosen = preferId?.takeIf { zoneFilter(it) }?.let { ask(it) }

        // The chosen room is playing and named the whole record. No other source
        // could add anything, so none is disturbed.
        if (chosen != null && chosen.state.isPlaying && quality(chosen) == WHOLE_RECORD) return chosen

        val candidates = ArrayList<Playing>()
        chosen?.let { candidates += it }
        val volunteered = eachSource(
            sources.map { source ->
                {
                    runCatching { source.nowPlaying(null)?.plainlyNamed() }
                        .onFailure { Log.w(TAG, "${source.name} would not answer: ${it.message}") }
                        .getOrNull()
                }
            }
        )
        for (playing in volunteered.filterNotNull()) {
            if (candidates.none { it.zoneId == playing.zoneId && it.source == playing.source }) {
                candidates += playing
            }
        }

        // A source volunteers its own best room, which may be one that is off. So
        // those go, and every enabled room nobody spoke for is asked directly.
        candidates.retainAll { zoneFilter(it.zoneId) }
        val remaining = zones().filter { zone -> candidates.none { it.zoneId == zone.id } }
        for (answer in askEachZone(remaining)) candidates += answer
        if (candidates.isEmpty()) return null

        // Playing beats paused, then a fuller answer, then the source order.
        val best = candidates
            .filter { quality(it) >= 0 }
            .minWithOrNull(
                compareBy(
                    { if (it.state.isPlaying) 0 else 1 },
                    { -quality(it) },
                    { sources.indexOfFirst { s -> s.name == it.source }.let { i -> if (i < 0) 99 else i } }
                )
            )
        if (best == null) {
            // A transport that says "playing" and names nothing. Drawing it would
            // make a blank card that looks like the app working.
            Log.i(TAG, "${candidates.size} answer(s), none of them describing a record")
            return null
        }
        if (chosen != null && best.source != chosen.source) {
            Log.i(
                TAG,
                "${best.source} describes ${best.zoneName} better than ${chosen.source} did"
            )
        }
        Log.d(TAG, "chose ${best.source}, ${best.zoneName}: ${best.artist} / ${best.album}")
        return best
    }

    /**
     * Every room and what it is playing, for the chooser.
     *
     * Two sources can see one room, so rooms sharing a name collapse to the best
     * answer. One speaker under two different names stays two rooms: a spare tile
     * is better than hiding a real room.
     */
    fun rooms(): List<Room> {
        val zones = zones()
        val playing = askEachZoneMap(zones, ::inZone)
        val all = zones.map { Room(it, playing[it.id]) }
        // Music steered from this device is one record in one room, however many of them say so.
        val steered = elsewhere()?.takeIf { steered -> all.any { it.plays(steered) } }
        return all.filter { it.zone.id != steered?.zoneId }
            .groupBy { Normalize.text(it.zone.name) }
            .map { (_, sharing) -> sharing.minWith(bestFirst) }
            .sortedBy { Normalize.text(it.zone.name) }
            .also { rooms ->
                Log.d(TAG, "rooms: " + rooms.joinToString { "${it.zone.name} ${it.playing?.state ?: "silent"}" })
            }
    }

    /** The order [nowPlaying] prefers answers in, over rooms. Lowest wins. */
    private val bestFirst: Comparator<Room> = compareBy(
        { room: Room -> if (room.playing?.state?.isPlaying == true) 0 else 1 },
        { room: Room -> -(room.playing?.let { quality(it) } ?: -1) },
        { room: Room ->
            sources.indexOfFirst { it.name.equals(room.zone.source, ignoreCase = true) }
                .let { if (it < 0) 99 else it }
        }
    )

    /**
     * What is playing in one room, and nothing else: a better answer about another
     * room is still a wrong one. Null when it is idle or describes nothing.
     */
    fun inZone(zoneId: String): Playing? {
        // A room that is off is not even asked.
        if (!zoneFilter(zoneId)) return null
        search.ready()
        return ask(zoneId)?.takeIf { quality(it) >= 0 }
    }

    /** The answers of these rooms, in the order given. A silent one is left out. */
    private fun askEachZone(zones: List<ZoneRef>): List<Playing> {
        // `ask` and not `inZone`: an answer describing nothing is kept, so that
        // nowPlaying can log that there was one.
        val answers = askEachZoneMap(zones, ::ask)
        return zones.mapNotNull { answers[it.id] }
    }

    /** The same by zone id, each source being asked by one thread. */
    private fun askEachZoneMap(
        zones: List<ZoneRef>,
        via: (String) -> Playing?
    ): Map<String, Playing> {
        if (zones.isEmpty()) return emptyMap()
        val groups = zones.groupBy { ZoneRef.sourceOf(it.id).orEmpty() }.values.toList()
        val perGroup = eachSource(
            groups.map { group ->
                { group.mapNotNull { zone -> via(zone.id)?.let { zone.id to it } } }
            }
        )
        val out = LinkedHashMap<String, Playing>()
        for (group in perGroup) for ((id, answer) in group) out[id] = answer
        return out
    }

    /** Asks whichever source owns this id. */
    private fun ask(zoneId: String): Playing? {
        val owner = ZoneRef.sourceOf(zoneId) ?: return null
        val source = sources.firstOrNull { it.name.equals(owner, ignoreCase = true) } ?: return null
        return runCatching { source.nowPlaying(ZoneRef.rawOf(zoneId))?.plainlyNamed() }
            .onFailure { Log.w(TAG, "${source.name} would not answer for $zoneId: ${it.message}") }
            .getOrNull()
    }

    private companion object {
        const val TAG = "Sources"
    }
}
