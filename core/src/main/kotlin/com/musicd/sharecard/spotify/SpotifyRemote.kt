package com.musicd.sharecard.spotify

import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.meta.urlEncode
import org.json.JSONArray
import org.json.JSONObject

/**
 * Play, pause, skip, another device, and an album from its start.
 *
 * Spotify takes a command before its own answers know of it. So each is followed by a few
 * questions until they agree, and one that never does is believed all the same: it was taken.
 */
internal class SpotifyRemote(
    private val api: SpotifyApi,
    private val player: SpotifyPlayer,
    private val store: SpotifyStore,
    private val pause: (Long) -> Unit = Thread::sleep
) {

    enum class Press(val wire: String) {
        PREVIOUS("previous"), PLAY("play"), PAUSE("pause"), NEXT("next");

        val skips: Boolean get() = this == PREVIOUS || this == NEXT

        companion object {
            fun of(wire: String): Press? = entries.firstOrNull { it.wire == wire }
        }
    }

    /** What can be set while a song goes on, as the page calls it and as Spotify is told. */
    enum class Dial(val wire: String, private val told: String) {
        SEEK("seek", "position_ms"), VOLUME("volume", "volume_percent"),
        SHUFFLE("shuffle", "state"), REPEAT("repeat", "state");

        internal fun command(to: String) = "${SpotifyPlayer.PLAYER}/$wire?$told=$to"

        /** What is on once it has been set to this. */
        internal fun set(on: OnDevice, to: String): OnDevice = when (this) {
            SEEK -> on.copy(atMs = to.toLong())
            VOLUME -> on.copy(device = on.device.copy(volume = to.toInt()))
            SHUFFLE -> on.copy(shuffled = to == "true")
            REPEAT -> on.copy(repeat = to)
        }

        /** Whether an answer already knows of it. The song has gone on since it was sought in. */
        internal fun isSet(on: OnDevice, to: String): Boolean =
            if (this == SEEK) on.atMs - to.toLong() in 0..SOUGHT_MS else set(on, to) == on

        fun takes(to: String): Boolean = when (this) {
            SEEK -> to.toLongOrNull()?.let { it >= 0 } == true
            VOLUME -> to.toIntOrNull() in 0..100
            SHUFFLE -> to == "true" || to == "false"
            REPEAT -> to == "off" || to == "context" || to == "track"
        }

        companion object {
            fun of(wire: String): Dial? = entries.firstOrNull { it.wire == wire }

            private const val SOUGHT_MS = 6_000L
        }
    }

    sealed interface Outcome {
        /** [on] is null where Spotify has not said yet. [another] says that it is not the album it was before. */
        data class Done(val device: Device, val on: OnDevice?, val another: Boolean = false) : Outcome

        /** Spotify is open on all of these and active on none, so somebody has to say. */
        data class Where(val devices: List<Device>) : Outcome
    }

    private val notes = AttemptLog(MAX_NOTES, "Spotify")

    fun attempts(): List<String> = notes.all()

    /**
     * What the buttons would act on now. Spotify may be a few seconds behind the phone, so an
     * answer that is not yet as this phone has it is asked for again, for a while: another song
     * than the one it [heard], or one that is [playing] when it is not.
     */
    fun look(heard: String = "", playing: Boolean? = null): Moment {
        val isBehind = { on: OnDevice -> !isSameSong(heard, on.track) || playing != null && playing != on.playing }
        player.known()?.takeUnless { it.on?.let(isBehind) == true }?.let { return it }
        var now = player.ask()
        var looks = 1
        while (now.on?.let(isBehind) == true && looks++ < LOOKS) {
            pause(BETWEEN_MS)
            now = player.ask()
        }
        return now
    }

    /** What the music can be sent to. */
    fun devices(): List<Device> = player.devices().filter { it.id.isNotEmpty() && !it.restricted }

    /** [to] says where to play when nothing is active, once somebody has been asked. */
    fun press(press: Press, to: String?): Outcome {
        val was = pressed(press)
        val device = was.device ?: return when (press) {
            Press.PLAY -> onOne(to) { move(it, null, play = true) }
            else -> throw SpotifyRefused(SpotifyApi.NOTHING_ON)
        }
        val before = was.on
        val on = when {
            !press.skips -> until { it.playing == (press == Press.PLAY) } ?: before?.copy(playing = press == Press.PLAY)
            else -> until { it.isAfter(before) } ?: before
        }
        return Outcome.Done(on?.device ?: device, on, another = isAnother(before, on))
    }

    fun set(dial: Dial, to: String): Outcome {
        val was = player.now() ?: throw SpotifyRefused(SpotifyApi.NOTHING_ON)
        // This phone may tell of it before Spotify has answered.
        if (dial == Dial.VOLUME) player.volume = to.toInt()
        tell("${dial.wire} $to on ${was.device.name}") { api.put(dial.command(to)) }
        // A slider is let go of many times over, and the player need not take a volume to the letter.
        val on = (if (dial == Dial.VOLUME) null else until { dial.isSet(it, to) }) ?: dial.set(was, to)
        return Outcome.Done(on.device, on)
    }

    /** One at a time: a second tap on "next" is about the song after the first one's. */
    @Synchronized
    private fun pressed(press: Press): Moment {
        val was = player.ask()
        val isSo = !press.skips && was.on?.playing == (press == Press.PLAY)
        if (was.device == null || isSo) return was
        val path = "${SpotifyPlayer.PLAYER}/${press.wire}"
        tell("${press.wire} on ${was.device.name}") { if (press.skips) api.post(path) else api.put(path) }
        return was
    }

    /** The music goes on where it was, on another device. */
    fun moveTo(id: String): Outcome = onOne(id) { move(it, player.now(), play = false) }

    private fun move(to: Device, was: OnDevice?, play: Boolean): Outcome {
        val body = JSONObject().put("device_ids", JSONArray().put(to.id))
        if (play) body.put("play", true)
        tell("moved to ${to.name}") { api.put(SpotifyPlayer.PLAYER, body) }
        val on = until { it.device.isSame(to) && (it.playing || !play) } ?: was?.copy(device = to)
        return Outcome.Done(on?.device ?: to, on)
    }

    /** The album or playlist at [uri] from the song at [place], where Spotify is active or on [to]. */
    fun start(uri: String, to: String?, place: Int = 0): Outcome {
        val now = if (to == null) player.ask() else null
        val here = now?.device
        return when {
            here == null -> onOne(to) { start(uri, place, it, null) }
            // Never from one player to another without being asked.
            here.restricted -> Outcome.Where(devices().ifEmpty { throw SpotifyRefused(notLetInto(here)) })
            else -> start(uri, place, here, now.on)
        }
    }

    /** By its address and not as a list of songs, so that Spotify knows it is playing an album. */
    private fun start(uri: String, place: Int, device: Device, before: OnDevice?): Outcome {
        // Also for the first song: shuffled, it would start anywhere.
        tell("$uri from ${place + 1} on ${device.name}") { play(uri, place, device.id) }
        store.change { it.copy(linedUp = LinedUp()) }
        val on = until { it.from == uri && it.playing && it.isAfter(before) }
        return Outcome.Done(on?.device ?: device, on, another = true)
    }

    /** From the song at [place] of the album or playlist at [uri], where Spotify is or on [device]. */
    fun play(uri: String, place: Int, device: String = "") {
        val where = if (device.isEmpty()) "" else "?device_id=" + urlEncode(device)
        val body = JSONObject().put("context_uri", uri).put("offset", JSONObject().put("position", place))
        api.put("${SpotifyPlayer.PLAYER}/play$where", body)
    }

    fun next() = api.post("${SpotifyPlayer.PLAYER}/${Press.NEXT.wire}")

    /** Has [go] take the music to this [song], and tells what is on then. */
    fun goTo(song: Upcoming, go: () -> Unit): Outcome {
        val was = player.ask()
        val device = was.device ?: throw SpotifyRefused(SpotifyApi.NOTHING_ON)
        tell("went to ${song.title}", go)
        val on = until { it.song == song.uri } ?: was.on
        return Outcome.Done(on?.device ?: device, on, another = isAnother(was.on, on))
    }

    /** On the device with this [id], or on the only one there is. */
    private fun onOne(id: String?, act: (Device) -> Outcome): Outcome {
        val open = devices()
        val one = if (id == null) open.singleOrNull() else open.firstOrNull { it.id == id }
        return when {
            one != null -> act(one)
            open.isEmpty() -> throw SpotifyRefused(NOT_OPEN)
            id != null -> throw SpotifyRefused("Spotify is no longer open there.")
            else -> Outcome.Where(open)
        }
    }

    private fun tell(what: String, command: () -> Unit) {
        try {
            command()
        } catch (e: SpotifyRefused) {
            notes.note("$what: refused. ${e.why}")
            throw e
        } finally {
            player.commanded()
        }
        notes.note(what)
    }

    /** What is on once it [agrees], or null. The command was taken, so no answer here is no failure. */
    private fun until(agrees: (OnDevice) -> Boolean): OnDevice? {
        repeat(LOOKS) { look ->
            if (look > 0) pause(BETWEEN_MS)
            val on = try {
                player.now()
            } catch (e: SpotifyRefused) {
                notes.note("what came of it is not known: ${e.why}")
                return null
            }
            if (on != null && agrees(on)) return on
        }
        notes.note("Spotify had not caught up after $LOOKS looks")
        return null
    }

    private fun isAnother(before: OnDevice?, now: OnDevice?): Boolean =
        before != null && now != null && (before.album != now.album || before.artist != now.artist)

    /** Whether a song has started since: another one, or the same from its beginning. */
    private fun OnDevice.isAfter(before: OnDevice?) =
        before == null || song != before.song || atMs < before.atMs

    /** The id may have changed on the way. */
    private fun Device.isSame(other: Device) = id == other.id || name == other.name

    companion object {
        /** Why there are no buttons for a [device] that Spotify keeps to itself. */
        fun notLetInto(device: Device) = "Spotify does not let other apps control ${device.name}."

        private const val MAX_NOTES = 8
        private const val LOOKS = 5
        private const val BETWEEN_MS = 400L
        private const val NOT_OPEN =
            "Spotify is not open anywhere. Open it on your phone or your player, and try again."
    }
}
