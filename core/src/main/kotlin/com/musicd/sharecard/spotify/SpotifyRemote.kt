package com.musicd.sharecard.spotify

import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.meta.urlEncode
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * Play, pause, skip, another device, and an album from its start.
 *
 * Spotify takes a command before its own answers know of it. So each is followed by a few
 * questions until they agree, and one that never does is believed all the same: it was taken.
 */
internal class SpotifyRemote(
    private val api: SpotifyApi,
    private val player: SpotifyPlayer,
    private val albums: SpotifyAlbums,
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

    sealed interface Outcome {
        /** [on] is null where Spotify has not said yet. [another] says that it is not the album it was before. */
        data class Done(val device: Device, val on: OnDevice?, val another: Boolean = false) : Outcome

        /** Spotify is open on all of these and active on none, so somebody has to say. */
        data class Where(val devices: List<Device>) : Outcome
    }

    private val commands = AtomicInteger()

    /** How many commands there have been: what was heard before the last one may no longer be so. */
    val given: Int get() = commands.get()

    private val notes = AttemptLog(MAX_NOTES, "Spotify")

    fun attempts(): List<String> = notes.all()

    /** What the buttons would act on now. */
    fun look(): Moment = player.ask()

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
            else -> until { it.song != before?.song || it.atMs < before.atMs } ?: before
        }
        return Outcome.Done(on?.device ?: device, on, another = isAnother(before, on))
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

    /** The album from its first song, where Spotify is active or on [to]. */
    fun start(album: String, artist: String, to: String?): Outcome {
        val uri = albums.addressOf(album, artist)
            ?: throw SpotifyRefused("Spotify does not have \"$album\" by $artist.")
        val here = if (to == null) player.ask().device else null
        return when {
            here == null -> onOne(to) { play(uri, it) }
            // Never from one player to another without being asked.
            here.restricted -> Outcome.Where(devices().ifEmpty { throw SpotifyRefused(notLetInto(here)) })
            else -> play(uri, here)
        }
    }

    /** By its address and not as a list of songs, so that Spotify knows it is playing an album. */
    private fun play(uri: String, device: Device): Outcome {
        val where = if (device.id.isEmpty()) "" else "?device_id=" + urlEncode(device.id)
        // Shuffled, it would start anywhere.
        val body = JSONObject().put("context_uri", uri).put("offset", JSONObject().put("position", 0))
        tell("$uri on ${device.name}") { api.put("${SpotifyPlayer.PLAYER}/play$where", body) }
        store.change { it.copy(linedUp = LinedUp()) }
        val on = until { it.from == uri && it.playing }
        return Outcome.Done(on?.device ?: device, on, another = true)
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
            commands.incrementAndGet()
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
