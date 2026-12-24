package com.musicd.sharecard.lms

import com.musicd.sharecard.Log
import com.musicd.sharecard.source.KnownAddresses
import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.Source
import com.musicd.sharecard.source.ZoneRef

/**
 * Lyrion Music Server as a [Source]. The server is asked rather than the player,
 * because it holds the library, the metadata and the artwork.
 *
 * It is found by broadcast, or at an address typed in by hand where a network
 * drops broadcasts.
 */
class LmsSource(
    private val client: LmsClient,
    /** Addresses typed in by hand, the same list a Sonos player can be named in. */
    private val hosts: () -> List<String> = { emptyList() },
    /** Servers that answered the broadcast. Injected so a test opens no socket. */
    private val discover: () -> List<LmsDiscovery.Server> = { LmsDiscovery.discover() },
    private val port: Int = LmsClient.DEFAULT_PORT,
    private val known: KnownAddresses = KnownAddresses.none(NAME)
) : Source {

    override val name: String = NAME

    /** The server that answered, as a base URL, or null while none has. */
    @Volatile
    private var base: String? = null

    @Volatile
    private var players: List<LmsClient.Player> = emptyList()

    @Volatile
    private var notes: List<String> = emptyList()

    /** Only until the first search: after that the server itself is known. */
    override fun askKnown() {
        if (base == null) settleOn(known.read(), emptyList())
    }

    /** The server known already is asked beside those that answer: a broadcast is easily lost. */
    override fun search(pressed: Boolean) {
        val found = ArrayList<String>()
        val servers = runCatching { discover() }
            .onFailure { found += "broadcast failed: ${it.message}" }
            .getOrDefault(emptyList())
        servers.mapTo(found) { "broadcast: ${it.name.ifEmpty { it.host }} at ${it.host}:${it.port}" }
        val typed = runCatching { hosts() }.getOrDefault(emptyList()).map { "http://$it:$port" }
        settleOn(servers.map { "http://${it.host}:${it.port}" } + known.read() + listOfNotNull(base) + typed, found)
    }

    /**
     * Takes the first of [servers] that has players. With none of them the old one is forgotten
     * too, or every later read would fail against a machine that has gone.
     */
    private fun settleOn(servers: List<String>, found: List<String>) {
        val asked = ArrayList<String>()
        for (server in servers.distinct()) {
            val answered = client.players(server)
            if (answered.isEmpty()) {
                asked += "$server -> no players"
                continue
            }
            base = server
            players = answered
            known.keep(listOf(server))
            notes = found + asked + "$server -> ${answered.size} player(s)"
            return
        }
        base = null
        players = emptyList()
        notes = found + asked +
            if (asked.isEmpty()) "no server found, and no address configured" else "asked ${asked.size}, none answered"
    }

    override fun zones(): List<ZoneRef> = players.map {
        ZoneRef(
            source = name,
            id = ZoneRef.idFor(name, it.id),
            name = it.name,
            rooms = listOf(it.name)
        )
    }

    override fun nowPlaying(zoneId: String?): Playing? {
        val server = base ?: return null
        // A named player is a lock: never answer for a neighbour instead.
        val candidates = if (zoneId != null) players.filter { it.id == zoneId } else players
        var fallback: Playing? = null
        for (player in candidates) {
            val playing = read(server, player) ?: continue
            if (playing.state.isPlaying) return playing
            if (fallback == null && !playing.isEmpty) fallback = playing
        }
        return fallback
    }

    private fun read(server: String, player: LmsClient.Player): Playing? = try {
        val now = LmsStatus.read(client.status(server, player.id), server)
        Playing(
            source = name,
            zoneId = ZoneRef.idFor(name, player.id),
            zoneName = player.name,
            album = now.album,
            artist = now.artist,
            track = now.title,
            state = now.state,
            isStream = now.isStream,
            artUrl = now.artUrl
        )
    } catch (e: Throwable) {
        Log.w(TAG, "${player.name} would not answer: ${e.message}")
        null
    }

    /** The server to send a command to, or null while none has answered. */
    fun serverBase(): String? = base

    /** Only the server: the players serve no artwork. */
    override fun artHosts(): Collection<String> =
        listOfNotNull(base?.substringAfter("://")?.substringBefore(':'))

    override fun diagnostics(): List<String> = notes + players.map {
        "  ${it.name} (${it.id})" + if (it.connected) "" else " — not connected"
    }

    /** Silent, because a house with no Lyrion in it is the ordinary case. */
    override fun notice(): String? = null

    private companion object {
        const val TAG = "Lms"
        const val NAME = "Lyrion"
    }
}
