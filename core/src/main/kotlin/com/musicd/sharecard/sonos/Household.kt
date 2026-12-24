package com.musicd.sharecard.sonos

import com.musicd.sharecard.Log
import com.musicd.sharecard.library.atOnce
import com.musicd.sharecard.source.KnownAddresses

/**
 * One group of rooms, which is the unit that actually plays: a grouped room has
 * no transport of its own, so the coordinator is the one to ask.
 */
data class Group(
    val coordinator: Zone,
    val members: List<Zone>
) {
    val uid: String get() = coordinator.uid

    /** "Kitchen" for a room on its own, "Kitchen + 2" when it leads a group. */
    val displayName: String
        get() = if (members.size <= 1) coordinator.name
        else "${coordinator.name} + ${members.size - 1}"

    val roomNames: List<String> get() = members.map { it.name }
}

/** Everything the card needs to know about one group's transport. */
data class ZoneState(
    val group: Group,
    val state: TransportState,
    val nowPlaying: NowPlaying,
    /** The transport URI, whose scheme tells a radio stream. */
    val currentUri: String = ""
) {
    val isPlaying: Boolean get() = state == TransportState.PLAYING

    /** Live radio rather than a record, told by the scheme of the transport URI. */
    val isStream: Boolean
        get() = STREAM_SCHEMES.any { currentUri.startsWith(it, ignoreCase = true) }

    private companion object {
        val STREAM_SCHEMES = listOf(
            "x-sonosapi-stream:", "x-rincon-mp3radio:", "x-sonosapi-radio:",
            "x-sonosapi-hls:", "aac:", "hls-radio:"
        )
    }
}

/**
 * The Sonos household: who is here, and what is playing.
 *
 * Nothing here polls. Speakers are asked when somebody opens the page or presses
 * Refresh, and only the topology is held in between.
 */
class Household(
    private val playerAt: (String) -> Transport,
    /** Addresses to try before searching, for networks that filter multicast. */
    seedHosts: List<String> = emptyList(),
    private val known: KnownAddresses = KnownAddresses.none("Sonos"),
    private val discover: () -> List<String> = { Ssdp.discover() },
    /** The multicast-free fallback. Injected so a test needs no network. */
    private val scan: () -> SonosScan.Result = { SonosScan.scan() }
) {

    /** Replaced and never changed, because a search adds to it while questions are answered. */
    @Volatile
    private var seeds: Set<String> = LinkedHashSet(seedHosts)

    private val remembered by lazy { known.read() }

    /** What the last discovery did, for the diagnostics page. */
    @Volatile
    var lastDiscovery: List<String> = emptyList()
        private set

    /**
     * Whether the last look reached any player. "Cannot see the household" and
     * "the household is quiet" must not be reported as the same thing.
     */
    @Volatile
    var reachable: Boolean = false
        private set

    @Volatile
    private var zones: List<Zone> = emptyList()

    /** The group the user last chose, so a refresh does not wander. */
    @Volatile
    var preferredZoneUid: String? = null

    val knownHosts: List<String>
        get() = (zones.mapNotNull { it.ip.takeIf(String::isNotEmpty) } + seeds + remembered).distinct()

    /**
     * Reads the household again from a player already known, and says whether one answered. Who
     * is grouped with whom changes far more often than who is here, and this is one request.
     */
    fun askKnown(): Boolean = read(fetchTopology(knownHosts))

    /** Searches for a player, for when none that is known answers. */
    fun search() {
        val notes = ArrayList<String>()
        if (knownHosts.isNotEmpty()) {
            notes += "${knownHosts.size} known address(es) did not answer; searching"
        }
        var found = discover()
        notes += "SSDP found ${found.size} player(s)"

        // Only after multicast has come back empty: this is hundreds of
        // connects where one datagram would have done.
        if (found.isEmpty()) {
            notes += "SSDP found nothing; scanning this device's own subnets for port ${Sonos.PORT}"
            val scanned = scan()
            notes += scanned.notes
            found = scanned.hosts
        }
        lastDiscovery = notes
        seeds = seeds + found
        // Nobody new to ask, so what the known ones said when they were asked still stands.
        if (found.isEmpty() || !read(fetchTopology(found))) {
            Log.w(
                TAG,
                "no player answered. tried ${knownHosts.size} host(s): ${knownHosts.take(8)}. " +
                    "discovery: $lastDiscovery"
            )
        }
    }

    /**
     * Takes in one player's description of the household. Without one the last good picture is
     * kept: a failed look is far more often a moment of wifi than a household that has gone.
     */
    private fun read(topology: String?): Boolean {
        reachable = topology != null
        if (topology == null) return false
        val parsed = parseZoneGroupState(topology)
        if (parsed.isEmpty()) return true

        zones = parsed
        // Every address is kept, so the next look does not need multicast.
        val addresses = parsed.mapNotNull { it.ip.takeIf(String::isNotEmpty) }
        seeds = seeds + addresses
        known.keep(addresses)
        Log.i(TAG, "topology: ${parsed.size} zones, ${groups().size} groups")
        return true
    }

    /** Why each host failed to describe the household, on the last attempt. */
    @Volatile
    var lastTopologyErrors: List<String> = emptyList()
        private set

    /**
     * The household as the first of [hosts] describes it. The others are asked only when that one
     * does not, and then together: speakers that are switched off are not waited for in turn.
     */
    private fun fetchTopology(hosts: List<String>): String? {
        val errors = ArrayList<String>()
        for (some in listOf(hosts.take(1), hosts.drop(1))) {
            val answers = atOnce(some.map { host -> { playerAt(host).zoneGroupState() } }, AT_ONCE)
            for ((host, answer) in some.zip(answers)) {
                val why = answer.exceptionOrNull()?.let(::reason)
                    ?: if (answer.getOrNull().isNullOrEmpty()) "answered, but with an empty topology" else continue
                // A warning, because this is what "no players found" is made of.
                Log.w(TAG, "$host would not describe the household: $why")
                errors += "$host — $why"
            }
            lastTopologyErrors = errors
            answers.firstNotNullOfOrNull { it.getOrNull()?.takeIf(String::isNotEmpty) }?.let { return it }
        }
        return null
    }

    private fun reason(e: Throwable): String =
        (e as? SoapError)?.detail ?: "${e.javaClass.simpleName}: ${e.message ?: "no message"}"

    /** The playable groups, in a stable order. */
    fun groups(): List<Group> {
        val all = zones
        val byUid = all.associateBy { it.uid }
        val out = LinkedHashMap<String, MutableList<Zone>>()

        for (zone in all) {
            if (!zone.playable) continue
            // A member whose coordinator is missing counts as its own, so that a
            // room the user can see in the Sonos app never vanishes here.
            val coordinatorUid =
                if (byUid.containsKey(zone.coordinatorUid)) zone.coordinatorUid else zone.uid
            out.getOrPut(coordinatorUid) { ArrayList() } += zone
        }

        return out.mapNotNull { (uid, members) ->
            val coordinator = byUid[uid] ?: return@mapNotNull null
            if (!coordinator.playable) return@mapNotNull null
            // Coordinator first and the rest by name, so a caption never reshuffles.
            val ordered = listOf(coordinator) +
                members.filter { it.uid != uid }.sortedBy { it.name.lowercase() }
            Group(coordinator, ordered)
        }.sortedBy { it.coordinator.name.lowercase() }
    }

    fun group(uid: String?): Group? {
        if (uid.isNullOrEmpty()) return null
        val all = groups()
        return all.firstOrNull { it.uid == uid }
        // A room grouped into another since is followed to its coordinator, which
        // is where its music now comes from.
            ?: all.firstOrNull { group -> group.members.any { it.uid == uid } }
    }

    /** Exactly what a coordinator reports, unparsed, for the diagnostics page. */
    fun rawFor(group: Group): Map<String, String> = try {
        playerAt(group.coordinator.ip).rawNowPlaying()
    } catch (e: Throwable) {
        mapOf("error" to "${e.javaClass.simpleName}: ${e.message ?: "no message"}")
    }

    /** What one group's transport is doing, asked directly. */
    fun stateOf(group: Group): ZoneState? {
        val player = playerAt(group.coordinator.ip)
        return try {
            val transport = player.transportState()
            val track = player.positionInfo()
            // A second call, so only when the first came back short: radio and
            // line-in put their name on the transport rather than the track.
            val (media, uri) = if (track.album.isEmpty() || track.isEmpty) {
                player.mediaInfo()
            } else {
                NowPlaying() to ""
            }
            ZoneState(group, transport, Didl.merge(track, media), uri)
        } catch (e: Throwable) {
            Log.w(TAG, "${group.coordinator.name} would not answer: ${e.message}")
            null
        }
    }

    /**
     * What one group is playing, and nothing else: a named room never answers
     * with a neighbour's music. Null when it is idle.
     */
    fun inGroup(uid: String): ZoneState? = group(uid)?.let { stateOf(it) }

    /**
     * What is on in the house. In order: the preferred group if it is playing,
     * any group that is playing, the preferred group paused, any group with
     * something on its transport, nothing.
     *
     * To ask about one room, use [inGroup].
     */
    fun nowPlaying(preferUid: String? = preferredZoneUid): ZoneState? {
        val groups = groups()
        if (groups.isEmpty()) return null

        val chosen = preferUid?.let { group(it) }
        // The chosen room first, so the common case is one round trip.
        val chosenState = chosen?.let { stateOf(it) }
        if (chosenState != null && chosenState.isPlaying) return chosenState

        val others = groups.filter { it.uid != chosen?.uid }.mapNotNull { stateOf(it) }
        others.firstOrNull { it.isPlaying }?.let { return it }

        if (chosenState != null && !chosenState.nowPlaying.isEmpty) return chosenState
        return others.firstOrNull { !it.nowPlaying.isEmpty } ?: chosenState
    }

    private companion object {
        const val TAG = "Household"

        /** How many speakers are asked side by side when the first of them is silent. */
        const val AT_ONCE = 8
    }
}
