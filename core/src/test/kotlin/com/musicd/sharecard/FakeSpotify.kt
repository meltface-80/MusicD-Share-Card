package com.musicd.sharecard

import com.musicd.sharecard.device.SongWatch
import com.musicd.sharecard.device.VolumeWatch
import com.musicd.sharecard.discover.GenreLookup
import com.musicd.sharecard.spotify.AddWhen
import com.musicd.sharecard.spotify.Spotify
import com.musicd.sharecard.spotify.SpotifyState
import com.musicd.sharecard.spotify.SpotifyStore
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Spotify's two servers, as its documentation describes them. Nothing here has met the real ones.
 *
 * An album's songs are called after it: "goo-1" is the first of "goo", and "goo 1" is its title.
 */
internal class FakeSpotify {

    private val server = MockWebServer()

    /** Everything asked, as "GET /v1/me/player". */
    val asked = mutableListOf<String>()

    /** What was sent to the sign-in. */
    val forms = mutableListOf<Map<String, String>>()

    /** The last list it was told to play. */
    var started: JSONObject? = null

    /** The songs put in its queue, in order. */
    val queued: List<String>
        get() = asked.filter { it.startsWith("POST /v1/me/player/queue?uri=") }
            .map { it.substringAfterLast("%3A").substringAfterLast(':') }

    /** What it knows, by id: the title, the artist and how many songs. */
    val albums = linkedMapOf<String, Triple<String, String, Int>>()

    /** Who sings a song, by "goo-1", where it matters. */
    val singers = mutableMapOf<String, String>()

    /** The ones that are no albums. */
    val singles = mutableSetOf<String>()

    /** What it says is playing, or null for nothing at all. */
    var player: JSONObject? = null

    /** What it says it is open on, by name, and which of them is the active one. */
    var devices = listOf<String>()
    var active: String? = null

    /** The ones that take no commands. */
    var restricted = setOf<String>()

    /** The ones that are no speaker. */
    var phones: Set<String> = emptySet()

    /** The ones whose volume is turned on themselves. */
    var fixed = setOf<String>()

    /** What plays after the last song of an album, and what it goes on with when nothing is active. */
    var after: String? = null
    var last: String? = null

    /** The songs it says are still to come. */
    var next = listOf<JSONObject>()

    /** What is in the library: albums by id, newest first, and playlists as they are given. */
    val saved = mutableListOf<String>()

    /** When an album was saved, and when it came out, for those where it matters. */
    val savedAt = mutableMapOf<String, String>()
    val released = mutableMapOf<String, String>()
    var playlists = listOf<JSONObject>()

    /** The albums of the songs that were played last, with the newest first. */
    val played = mutableListOf<String>()

    /** Before the part of the library from some place on is given. */
    var beforePart: (Int) -> Unit = {}

    /** Another that does what it is told, and says whether it did. */
    var obeys: (String, JSONObject) -> Boolean = { _, _ -> false }

    /** The songs of its playlists by id, as "goo-1", or nothing where one cannot be played. */
    val lists = mutableMapOf<String, List<String>>()

    /** How many answers about what is playing still know nothing of the last command. */
    var behind = 0

    /** What the last command changes, once the answers know of it. */
    private var coming: (() -> Unit)? = null

    /** An answer of its own for a request, before the usual one. */
    var instead: (String) -> MockResponse? = { null }

    var signsIn: () -> MockResponse = {
        MockResponse().setBody("""{"access_token":"access-1","refresh_token":"refresh-2","expires_in":3600}""")
    }

    val accounts: String get() = server.url("/accounts").toString()
    val api: String get() = server.url("/v1").toString()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = synchronized(asked) { answer(request) }
        }
        server.start()
    }

    fun stop() = server.shutdown()

    private fun answer(request: RecordedRequest): MockResponse {
        val path = request.path.orEmpty()
        val body = request.body.readUtf8()
        val line = "${request.method} $path"
        asked += line
        if (path == "/accounts/api/token") {
            forms += body.split("&").associate {
                it.substringBefore("=") to java.net.URLDecoder.decode(it.substringAfter("="), "UTF-8")
            }
            return signsIn()
        }
        instead(line)?.let { return it }
        return when {
            line == "GET /v1/me/player" -> caughtUp()?.let { MockResponse().setBody(it.toString()) }
                ?: MockResponse().setResponseCode(204)
            line == "GET /v1/me/player/queue" ->
                MockResponse().setBody(JSONObject().put("queue", JSONArray(next))
                    .put("currently_playing", player?.optJSONObject("item") ?: JSONObject.NULL).toString())
            line == "GET /v1/me/player/devices" ->
                MockResponse().setBody(JSONObject().put("devices", JSONArray(devices.map(::device))).toString())
            line.startsWith("PUT /v1/me/player") || line.startsWith("POST /v1/me/player/") && "/queue" !in line -> {
                obey(line.substringAfter("/me/player").removePrefix("/"), body)
                MockResponse().setResponseCode(204)
            }
            line.startsWith("POST /v1/me/player/queue") -> MockResponse().setResponseCode(204)
            line.startsWith("GET /v1/me/player/recently-played") -> MockResponse().setBody(
                JSONObject().put("items", JSONArray(played.map { JSONObject().put("track", coming(it, 1)) })).toString()
            )
            "/v1/me/library" in line -> library(line)
            line.startsWith("GET /v1/me/albums") -> part(request, saved.map {
                JSONObject().put("added_at", savedAt[it] ?: "2020-01-01T00:00:00Z").put("album", record(it))
            })
            line.startsWith("GET /v1/me/playlists") -> part(request, playlists)
            line.startsWith("GET /v1/playlists/") -> lists[line.substringAfter("playlists/").substringBefore('/')]
                ?.let { list -> part(request, list.map { entry(it, "item") }) } ?: MockResponse().setResponseCode(404)
            line.startsWith("GET /v1/me/tracks") -> part(request, lists.getValue(LIKED).map { entry(it, "track") })
            line.startsWith("GET /v1/search") -> found(request)
            line.startsWith("GET /v1/albums/") -> MockResponse().setBody(songs(request).toString())
            else -> MockResponse().setResponseCode(404)
        }
    }

    private fun library(line: String): MockResponse {
        val ids = line.substringAfter("uris=").replace("%3A", ":").split(",").map { it.substringAfterLast(':') }
        if (line.startsWith("GET")) return MockResponse().setBody(JSONArray(ids.map { it in saved }).toString())
        if (line.startsWith("PUT")) saved.addAll(0, ids) else saved.removeAll(ids)
        return MockResponse().setResponseCode(200)
    }

    private fun part(request: RecordedRequest, all: List<JSONObject>): MockResponse {
        val url = checkNotNull(request.requestUrl)
        beforePart(url.queryParameter("offset")!!.toInt())
        val items = all.drop(url.queryParameter("offset")!!.toInt()).take(url.queryParameter("limit")!!.toInt())
        return MockResponse().setBody(JSONObject().put("total", all.size).put("items", JSONArray(items)).toString())
    }

    private fun caughtUp(): JSONObject? {
        if (behind > 0 && coming != null) behind-- else coming?.let { it(); coming = null }
        return player
    }

    private fun entry(song: String, under: String) = JSONObject().put(under,
        if (song.isEmpty()) JSONObject.NULL else track(song.substringBefore('-'), song.substringAfter('-').toInt()))

    private fun obey(command: String, body: String) {
        val said = if (body.isEmpty()) JSONObject() else JSONObject(body)
        if (command.startsWith("play") && body.isNotEmpty()) started = said
        if (obeys(command, said)) return
        if ('=' in command && "device_id" !in command) {
            coming = { set(command.substringBefore('?'), command.substringAfter('=')) }
            return
        }
        if (said.has("uris")) return
        val to = said.optJSONArray("device_ids")?.getString(0) 
            ?: java.net.URLDecoder.decode(command.substringAfter("device_id=", ""), "UTF-8")
        coming = {
            when (command.substringBefore('?')) {
                "pause" -> player?.put("is_playing", false)
                "next" -> skip(1)
                "previous" -> skip(-1)
                "play" -> {
                    val album = said.str("context_uri").substringAfterLast(':')
                    val place = said.optJSONObject("offset")?.optInt("position") ?: 0
                    if (album.isEmpty()) player?.put("is_playing", true) else plays(album, place + 1, 0)
                }
                else -> {
                    if (player == null) plays(checkNotNull(last), 3)
                    if (said.has("play")) player?.put("is_playing", said.getBoolean("play"))
                }
            }
            if (to.isNotEmpty()) on(to.removePrefix("id-"))
        }
    }

    private fun set(what: String, to: String) {
        val now = checkNotNull(player)
        when (what) {
            "seek" -> now.put("progress_ms", to.toLong())
            "shuffle" -> now.put("shuffle_state", to == "true")
            "repeat" -> now.put("repeat_state", to)
            "volume" -> now.getJSONObject("device").put("volume_percent", to.toInt())
        }
    }

    /** Before the first song is the start of the first song. */
    private fun skip(by: Int) {
        val on = checkNotNull(player).getJSONObject("item").getString("uri").substringAfterLast(':')
        val id = on.substringBeforeLast('-')
        val number = on.substringAfterLast('-').toInt() + by
        val device = player?.optJSONObject("device")
        if (number > albums.getValue(id).third) plays(checkNotNull(after), 1, 0) else plays(id, maxOf(1, number), 0)
        player?.put("device", device)
    }

    private fun device(name: String) = JSONObject().put("id", "id-$name").put("name", name)
        .put("type", if (name in phones) "Smartphone" else "Speaker")
        .put("is_active", name == active).put("is_restricted", name in restricted)
        .put("supports_volume", name !in fixed).put("volume_percent", 40)

    /** What is playing now is playing [on] this. */
    fun on(name: String) {
        active = name
        checkNotNull(player).put("device", device(name))
    }

    /** All it has, whatever was asked for. */
    private fun found(request: RecordedRequest): MockResponse {
        val from = request.requestUrl!!.queryParameter("offset")?.toInt() ?: 0
        val rows = albums.keys.drop(from).take(request.requestUrl!!.queryParameter("limit")!!.toInt())
            .map { record(it).put("album_type", if (it in singles) "single" else "album") }
        val answer = JSONObject().put("total", albums.size).put("items", JSONArray(rows))
        return MockResponse().setBody(JSONObject().put("albums", answer).toString())
    }

    private fun songs(request: RecordedRequest): JSONObject {
        val url = checkNotNull(request.requestUrl)
        val id = url.pathSegments[2]
        val from = url.queryParameter("offset")!!.toInt()
        val total = albums.getValue(id).third
        val page = (from + 1..minOf(total, from + url.queryParameter("limit")!!.toInt())).map { track(id, it) }
        return JSONObject().put("total", total).put("items", JSONArray(page))
    }

    /** The song as the list of what is to come has it. */
    fun coming(id: String, number: Int): JSONObject =
        track(id, number).put("artists", acts(singers["$id-$number"] ?: "A Guest")).put("album", record(id))

    private fun track(id: String, number: Int) = JSONObject().put("uri", "spotify:track:$id-$number")
        .put("name", "$id $number").put("disc_number", 1).put("track_number", number)
        .put("duration_ms", LENGTH_MS).put("artists", acts(albums[id]?.second.orEmpty()))

    /** Song [number] of an album is on, [atMs] into its five minutes, played [from] something. */
    fun plays(id: String, number: Int, atMs: Long = 60_000, from: String? = "spotify:album:$id") {
        player = JSONObject().put("is_playing", true).put("shuffle_state", false).put("progress_ms", atMs)
            .put("context", if (from == null) JSONObject.NULL else JSONObject().put("uri", from))
            .put(
                "item", coming(id, number).put("type", "track")
            )
    }

    private fun record(id: String) = JSONObject().put("uri", "spotify:album:$id")
        .put("name", albums[id]?.first.orEmpty()).put("artists", acts(albums[id]?.second.orEmpty()))
        .put("release_date", released[id] ?: "1990-06-26").put("total_tracks", albums[id]?.third ?: 0)
        .put("images", JSONArray(listOf(640, 300, 64).map {
            JSONObject().put("width", it).put("url", "https://i.scdn.co/image/$id" + if (it == 640) "" else "-$it")
        }))

    private fun acts(names: String) = JSONArray(names.split(" & ").map { JSONObject().put("name", it) })

    fun account(
        store: SpotifyStore, songs: SongWatch = SongWatch.NONE,
        genres: GenreLookup = GenreLookup({ null }), dir: File? = null, volume: VolumeWatch = VolumeWatch.NONE
    ) = Spotify(
        OkHttpClient(), store, { "http://127.0.0.1:8748/spotify" }, songs, volume, genres, dir, accounts, api,
        pause = {
            waits++
            now += it
        },
        clock = { now }
    )

    /** The time by its account's clock. */
    @Volatile
    var now = 1_800_000_000_000L

    /** How often it was left alone for a moment before it was asked again. */
    @Volatile
    var waits = 0

    companion object {
        const val LENGTH_MS = 300_000L

        /** By somebody who signed in before there was a library here, unless there is a [scope]. */
        fun signedIn(addWhen: AddWhen = AddWhen.NOW, scope: String = ""): SpotifyStore =
            SpotifyStore.inMemory(SpotifyState(CLIENT, "refresh-1", scope, addWhen))

        const val LIKED = "liked"
        const val CLIENT = "0123456789abcdef0123456789abcdef"

        fun refuses(code: Int, message: String = "", reason: String = ""): MockResponse =
            MockResponse().setResponseCode(code).setBody(
                JSONObject().put("error", JSONObject().put("message", message).put("reason", reason)).toString()
            )

        fun uris(id: String, songs: IntRange) = songs.map { "spotify:track:$id-$it" }
    }
}
