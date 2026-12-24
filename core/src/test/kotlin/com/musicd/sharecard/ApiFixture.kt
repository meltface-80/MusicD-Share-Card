package com.musicd.sharecard

import com.musicd.sharecard.api.ArtProxy
import com.musicd.sharecard.api.Assets
import com.musicd.sharecard.api.CardApi
import com.musicd.sharecard.device.SongWatch
import com.musicd.sharecard.discover.Alike
import com.musicd.sharecard.discover.NewMusic
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.lms.LmsQueue
import com.musicd.sharecard.log.EventLog
import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.Metadata
import com.musicd.sharecard.meta.QobuzAlbum
import com.musicd.sharecard.meta.ServicesHere
import com.musicd.sharecard.meta.StreamingLinks
import com.musicd.sharecard.meta.Updater
import com.musicd.sharecard.meta.metadataHttpClient
import com.musicd.sharecard.roon.RoonBrowse
import com.musicd.sharecard.settings.Settings
import com.musicd.sharecard.settings.SettingsStore
import com.musicd.sharecard.sonos.Household
import com.musicd.sharecard.sonos.NowPlaying
import com.musicd.sharecard.sonos.SonosScan
import com.musicd.sharecard.sonos.SonosSource
import com.musicd.sharecard.sonos.TransportState
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.spotify.Spotify
import org.json.JSONObject

/** A request from the device running the app, which is trusted without a PIN. */
internal const val ON_DEVICE = "127.0.0.1"

/** A request from a browser across the house, which is not. */
internal const val ON_LAN = "192.168.0.50"

/** A [CardApi] with nothing in it but what a test names. */
internal fun cardApi(
    sources: Sources = Sources(emptyList()),
    settings: SettingsStore = SettingsStore.inMemory(),
    assets: Assets = Assets { null },
    shelf: CacheStore = CacheStore.NONE,
    pin: () -> String = { "" },
    hostNotes: () -> List<String> = { emptyList() },
    updater: Updater? = null,
    qobuz: QobuzAlbum? = null,
    alike: Alike? = null,
    roonBrowse: RoonBrowse? = null,
    lmsQueue: LmsQueue? = null,
    events: EventLog? = null,
    spotify: Spotify? = null,
    metadata: Metadata? = null,
    newMusic: NewMusic? = null,
    installed: (String) -> Boolean = { true },
    songWatch: SongWatch = SongWatch.NONE
): CardApi {
    val http = metadataHttpClient()
    return CardApi(
        sources, metadata ?: Metadata(http, "test", shelf), ArtProxy(http), assets, "1.0.0",
        hostNotes = hostNotes, pin = pin, updater = updater,
        services = ServicesHere(installed), qobuz = qobuz,
        alike = alike, settingsStore = settings, roonBrowse = roonBrowse,
        lmsQueue = lmsQueue, events = events, spotify = spotify, newMusic = newMusic,
        songWatch = songWatch
    )
}

internal fun CardApi.send(
    method: String,
    path: String,
    query: Map<String, String> = emptyMap(),
    body: String = "",
    from: String = ON_LAN,
    headers: Map<String, String> = emptyMap()
): Response = handle(Request(method, path, query, headers, body.toByteArray(), false, from))

internal fun CardApi.get(
    path: String,
    query: Map<String, String> = emptyMap(),
    from: String = ON_LAN
): Response = send("GET", path, query, from = from)

internal fun CardApi.post(
    path: String,
    body: String = "",
    from: String = ON_LAN,
    query: Map<String, String> = emptyMap()
): Response = send("POST", path, query, body, from)

/** What the page would parse out of the answer. */
internal val Response.text: String get() = String(body, Charsets.UTF_8)
internal val Response.json: JSONObject get() = JSONObject(text)

/** A shelf holding exactly these entries under one [name], all still in date. */
internal fun shelfWith(name: String, vararg entries: Pair<String, String>) = object : CacheStore {
    private val stamped = entries.associate { (key, value) ->
        key to System.currentTimeMillis().toString() + "|" + value
    }
    override fun load(namespace: String) = if (namespace == name) stamped else emptyMap()
    override fun put(namespace: String, key: String, value: String) {}
    override fun remove(namespace: String, key: String) {}
}

/** Everything on both shelves. */
internal infix fun CacheStore.and(other: CacheStore) = object : CacheStore by this {
    override fun load(namespace: String) = this@and.load(namespace) + other.load(namespace)
}

/** A Sonos household of two rooms, both silent until a test starts one. */
internal class TwoRooms {

    val livingRoom = FakePlayer("10.0.0.1", topology = TOPOLOGY)
    val study = FakePlayer("10.0.0.3", topology = TOPOLOGY)
    private val players = mapOf("10.0.0.1" to livingRoom, "10.0.0.3" to study)

    fun household() = Household(
        playerAt = { ip -> players.getValue(ip) },
        seedHosts = listOf("10.0.0.1"),
        discover = { emptyList() },
        scan = { SonosScan.Result(emptyList(), emptyList()) }
    )

    fun sources() = Sources(listOf(SonosSource(household())))

    /**
     * The api over these rooms, with every room and every service switched on.
     * Both are off until somebody chooses them; [SettingsApiTest] covers that.
     */
    fun api(
        shelf: CacheStore = CacheStore.NONE,
        assets: Assets = Assets { null },
        alike: Alike? = null
    ): CardApi {
        val sources = sources()
        val everything = Settings(
            enabledZones = sources.allZones().map { it.id }.toSet(),
            enabledServices = StreamingLinks.services().map { it.service }.toSet()
        )
        return cardApi(
            sources, SettingsStore.inMemory(everything), assets, shelf,
            qobuz = QobuzAlbum(metadataHttpClient(), "test"), alike = alike
        )
    }

    companion object {
        const val LIVING_ROOM = "sonos:RINCON_A"
        const val STUDY = "sonos:RINCON_C"

        private val TOPOLOGY = """
            <ZoneGroupState><ZoneGroups>
              <ZoneGroup Coordinator="RINCON_A" ID="g1">
                <ZoneGroupMember UUID="RINCON_A" ZoneName="Living Room"
                  Location="http://10.0.0.1:1400/x"/>
              </ZoneGroup>
              <ZoneGroup Coordinator="RINCON_C" ID="g2">
                <ZoneGroupMember UUID="RINCON_C" ZoneName="Study"
                  Location="http://10.0.0.3:1400/x"/>
              </ZoneGroup>
            </ZoneGroups></ZoneGroupState>
        """.trimIndent()
    }
}

/** Puts [record] on this player's transport and presses play. */
internal fun FakePlayer.play(record: NowPlaying) {
    state = TransportState.PLAYING
    track = record
}
