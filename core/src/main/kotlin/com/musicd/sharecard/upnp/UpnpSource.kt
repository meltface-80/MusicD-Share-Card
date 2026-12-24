package com.musicd.sharecard.upnp

import com.musicd.sharecard.Log
import com.musicd.sharecard.library.atOnce
import com.musicd.sharecard.sonos.Didl
import com.musicd.sharecard.sonos.NowPlaying
import com.musicd.sharecard.sonos.SoapClient
import com.musicd.sharecard.sonos.Ssdp
import com.musicd.sharecard.sonos.TransportState
import com.musicd.sharecard.source.KnownAddresses
import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.Source
import com.musicd.sharecard.source.StreamHosts
import com.musicd.sharecard.source.ZoneRef
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Any DLNA / UPnP MediaRenderer on the network.
 *
 * It is the conversation a Sonos player has, without the fixed paths: SSDP finds a
 * renderer's description, and the description names its AVTransport control URL.
 *
 * Sonos players answer the same search and are skipped, because SonosSource
 * understands their grouping.
 */
class UpnpSource(
    private val soap: SoapClient,
    http: OkHttpClient,
    private val known: KnownAddresses = KnownAddresses.none(NAME),
    /** Finds description URLs, which are at no fixed path. */
    private val discover: (String) -> List<String> = { st -> Ssdp.discoverLocations(st) }
) : Source {

    override val name: String = NAME

    /** A renderer is in the same house, so one that cannot be reached is not waited for long. */
    private val http = http.newBuilder().connectTimeout(2, TimeUnit.SECONDS).build()

    @Volatile
    private var renderers: List<Renderer> = emptyList()

    /** Whoever is streaming into these renderers may serve the cover too. */
    private val streamHosts = StreamHosts()

    @Volatile
    private var notes: List<String> = emptyList()

    /** Only until the first search: after that the renderers themselves are known. */
    override fun askKnown() {
        if (renderers.isEmpty()) describe(known.read(), ArrayList())
    }

    /** A search can miss one that is there, so those known already are asked beside what it found. */
    override fun search(pressed: Boolean) {
        val lines = ArrayList<String>()
        val found = runCatching { discover(MEDIA_RENDERER_ST) }
            .onFailure { lines += "search failed: ${it.message}" }
            .getOrDefault(emptyList())
            .distinct()
        lines += "SSDP found ${found.size} renderer description(s)"
        describe(found + known.read(), lines)
    }

    /** Takes the renderers from what is described at [locations]. */
    private fun describe(locations: List<String>, lines: MutableList<String>) {
        val asked = locations.distinct()
        val answers = atOnce(asked.map { at -> { fetch(at)?.let { Description.parse(it, at) } } }, AT_ONCE)
        val found = LinkedHashMap<String, Pair<String, Renderer>>()
        for ((location, answer) in asked.zip(answers)) {
            val description = answer.getOrNull()
            val renderer = description?.renderer
            lines += when {
                renderer == null -> "$location: no usable device description"
                description.isSonos -> "${renderer.host}: Sonos, left to the Sonos source"
                else -> "${renderer.host}: ${renderer.friendlyName}"
            }
            if (renderer != null && !description.isSonos) found.putIfAbsent(renderer.udn, location to renderer)
        }
        renderers = found.values.map { it.second }
        known.keep(found.values.map { it.first })
        notes = lines
    }

    /** Asks each queue service what it can be asked, which is one GET apiece. */
    private fun withQueueActions(renderer: Renderer): Renderer {
        val actions = LinkedHashMap<String, List<String>>()
        val signatures = LinkedHashMap<String, List<String>>()
        for (service in renderer.services) {
            if (!QueueServices.isQueue(service.type)) continue
            val scpd = fetch(service.scpdUrl ?: continue)
            val called = QueueServices.shortName(service.type)
            actions[called] = read(scpd, QueueServices::actions)
            if (scpd != null) signatures[called] = read(scpd, QueueServices::signatures)
        }
        return renderer.copy(queueActions = actions, queueSignatures = signatures)
    }

    /** One unreadable document must not cost the whole scan. */
    private fun read(scpd: String?, parse: (String) -> List<String>): List<String> =
        scpd?.let { runCatching { parse(it) }.getOrNull() }.orEmpty()

    private fun fetch(url: String): String? = try {
        http.newCall(Request.Builder().url(url).header("Connection", "close").build())
            .execute().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
    } catch (e: Exception) {
        Log.d(TAG, "$url did not answer: ${e.message}")
        null
    }

    override fun zones(): List<ZoneRef> = renderers.map {
        ZoneRef(
            source = name,
            id = ZoneRef.idFor(name, it.udn),
            name = it.friendlyName,
            rooms = listOf(it.friendlyName)
        )
    }

    override fun nowPlaying(zoneId: String?): Playing? {
        val candidates =
            if (zoneId != null) renderers.filter { it.udn == zoneId } else renderers
        var fallback: Playing? = null
        for (renderer in candidates) {
            val playing = read(renderer) ?: continue
            if (playing.state.isPlaying) return playing
            if (fallback == null && !playing.isEmpty) fallback = playing
        }
        return fallback
    }

    private fun avt(renderer: Renderer, action: String): Map<String, String> =
        soap.call(
            renderer.controlUrl, AV_TRANSPORT, action,
            listOf<Pair<String, Any>>("InstanceID" to 0)
        )

    private fun read(renderer: Renderer): Playing? = try {
        val transport = TransportState.of(
            avt(renderer, "GetTransportInfo")["CurrentTransportState"].orEmpty()
        )
        val track = Didl.parse(avt(renderer, "GetPositionInfo")["TrackMetaData"].orEmpty())

        // GetPositionInfo describes the track and GetMediaInfo the transport. A
        // station's name, and whatever a Connect service is playing, may be only on
        // the second. It is a round trip, so it is made only when the first reply
        // came back short.
        val media = if (track.album.isEmpty() || track.isEmpty) {
            Didl.parse(avt(renderer, "GetMediaInfo")["CurrentURIMetaData"].orEmpty())
        } else {
            NowPlaying()
        }
        val np = Didl.merge(track, media)

        // The only metadata some radio streams ever send.
        val announced = if (np.artist.isEmpty() && np.streamContent.isNotEmpty()) {
            Didl.splitStreamContent(np.streamContent)
        } else {
            null
        }

        streamHosts.remember(np.uri)
        Playing(
            source = name,
            zoneId = ZoneRef.idFor(name, renderer.udn),
            zoneName = renderer.friendlyName,
            album = np.displayAlbum.ifEmpty { announced?.second.orEmpty() },
            artist = np.displayArtist.ifEmpty { announced?.first.orEmpty() },
            track = np.track.ifEmpty { announced?.second.orEmpty() }
                .let { if (Didl.looksLikeStreamId(it)) "" else it },
            state = when (transport) {
                TransportState.PLAYING -> PlayState.PLAYING
                TransportState.PAUSED -> PlayState.PAUSED
                TransportState.STOPPED -> PlayState.STOPPED
                else -> PlayState.UNKNOWN
            },
            artUrl = Didl.absoluteArt(np.artUri, "http://${renderer.host}")
        )
    } catch (e: Throwable) {
        Log.w(TAG, "${renderer.friendlyName} would not answer: ${e.message}")
        null
    }

    override fun artHosts(): Collection<String> =
        renderers.map { it.host } + streamHosts.hosts()

    override fun diagnostics(): List<String> = notes + renderers.map(::withQueueActions).flatMap(::report)

    private fun report(renderer: Renderer): List<String> {
        val types = renderer.services.map { it.type }
        return listOf(
            "  ${renderer.friendlyName} -> ${renderer.controlUrl}",
            "    services: " +
                types.joinToString(", ") { QueueServices.shortName(it) }.ifEmpty { "none listed" },
            "    can be asked to queue: " + QueueServices.describe(types)
        ) + rawReply(renderer) + renderer.queueActions.map { (name, actions) ->
            "    $name actions: " +
                actions.joinToString(", ").ifEmpty { "none published, or it would not answer" }
        } + renderer.queueSignatures.flatMap { (name, signatures) ->
            signatures.map { "    $name $it" }
        }
    }

    /**
     * Exactly what the renderer said, unparsed. Both metadata replies are always
     * asked for, because which of the two a Connect session fills in is the thing
     * to find out.
     */
    private fun rawReply(renderer: Renderer): List<String> =
        listOf("GetTransportInfo", "GetPositionInfo", "GetMediaInfo").flatMap { action ->
            try {
                val fields = avt(renderer, action).entries
                    .filter { it.value.isNotBlank() }
                    .map { "      ${it.key}: ${snippet(it.value)}" }
                listOf("    $action:") + fields.ifEmpty {
                    listOf("      answered, every field empty")
                }
            } catch (e: Throwable) {
                listOf("    $action: ${e.javaClass.simpleName}: ${e.message ?: "no message"}")
            }
        }

    internal companion object {
        const val TAG = "Upnp"
        const val NAME = "UPnP"
        const val MEDIA_RENDERER_ST = "urn:schemas-upnp-org:device:MediaRenderer:1"
        const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"

        const val AT_ONCE = 8

        /** Well past where a title, an artist and an album have all appeared. */
        const val MAX_RAW = 600

        /** One reply on one line. A cut one says how long it was. */
        fun snippet(value: String): String {
            val flat = buildString {
                for (c in value) {
                    val ch = if (c.isWhitespace()) ' ' else c
                    if (ch == ' ' && (isEmpty() || last() == ' ')) continue
                    append(ch)
                }
            }.trim()
            if (flat.length <= MAX_RAW) return flat
            return flat.take(MAX_RAW) + "… (" + flat.length + " chars)"
        }
    }
}
