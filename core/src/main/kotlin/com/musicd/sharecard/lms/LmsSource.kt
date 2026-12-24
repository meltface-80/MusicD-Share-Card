package com.musicd.sharecard.lms

import com.musicd.sharecard.Log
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
    private val port: Int = LmsClient.DEFAULT_PORT
) : Source {

    override val name: String = NAME

    /** The server that answered, as a base URL, or null while none has. */
    @Volatile
    private var base: String? = null

    @Volatile
    private var players: List<LmsClient.Player> = emptyList()

    @Volatile
    private var notes: List<String> = emptyList()

    @Volatile
    private var scannedAt: Long = 0

    override fun refresh() {
        scannedAt = 0
        base = null
        scan()
    }

    /**
     * Finds a server and remembers it until it stops answering. Not finding one
     * is remembered too: most houses have none, and searching again on every
     * question would put a broadcast into every request.
     */
    @Synchronized
    private fun scan() {
        val known = base
        if (System.currentTimeMillis() - scannedAt < RESCAN_MS) return
        scannedAt = System.currentTimeMillis()

        val found = ArrayList<String>()
        val candidates = LinkedHashSet<String>()
        known?.let { candidates += it }
        for (server in runCatching { discover() }.getOrElse {
            found += "broadcast failed: ${it.message}"
            emptyList()
        }) {
            candidates += "http://${server.host}:${server.port}"
            found += "broadcast: ${server.name.ifEmpty { server.host }} at ${server.host}:${server.port}"
        }
        for (host in runCatching { hosts() }.getOrDefault(emptyList())) {
            candidates += "http://$host:$port"
        }
        if (candidates.isEmpty()) {
            notes = found + "no server found, and no address configured"
            players = emptyList()
            return
        }

        for (candidate in candidates) {
            val answered = client.players(candidate)
            if (answered.isEmpty()) {
                found += "$candidate -> no players"
                continue
            }
            base = candidate
            players = answered
            notes = found + "$candidate -> ${answered.size} player(s)"
            return
        }
        // The old server is forgotten too, or every later read would fail
        // against a machine that has gone.
        base = null
        players = emptyList()
        notes = found + "asked ${candidates.size}, none answered"
    }

    override fun zones(): List<ZoneRef> {
        scan()
        return players.map {
            ZoneRef(
                source = name,
                id = ZoneRef.idFor(name, it.id),
                name = it.name,
                rooms = listOf(it.name)
            )
        }
    }

    override fun nowPlaying(zoneId: String?): Playing? {
        scan()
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

    /** The server to send a command to, looking for it first. Null when there is none. */
    fun serverBase(): String? {
        scan()
        return base
    }

    /** Only the server: the players serve no artwork. */
    override fun artHosts(): Collection<String> =
        listOfNotNull(base?.substringAfter("://")?.substringBefore(':'))

    override fun diagnostics(): List<String> {
        scan()
        return notes + players.map {
            "  ${it.name} (${it.id})" + if (it.connected) "" else " — not connected"
        }
    }

    /** Silent, because a house with no Lyrion in it is the ordinary case. */
    override fun notice(): String? = null

    private companion object {
        const val TAG = "Lms"
        const val NAME = "Lyrion"

        const val RESCAN_MS = 60_000L
    }
}
