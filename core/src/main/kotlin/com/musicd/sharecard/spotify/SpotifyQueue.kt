package com.musicd.sharecard.spotify

import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.SoundQuality
import com.musicd.sharecard.meta.urlEncode
import org.json.JSONArray
import org.json.JSONObject

/**
 * Puts a record after the one Spotify is playing.
 *
 * Spotify's own queue takes a song only as "the next one", which lands in the middle of an album.
 * So a record goes in there only once nothing is left to come before it, and until then there
 * are two ways, and the person chooses: start the list again with the record on the end, or wait
 * for the last song. See [AddWhen].
 */
internal class SpotifyQueue(
    private val api: SpotifyApi,
    private val albums: SpotifyAlbums,
    private val store: SpotifyStore,
    private val waiting: Waiting,
    /** Hears of every song from now on. False where Android does not allow it. */
    private val listen: () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis
) {

    /** [said] is for the button, and [detail] is what went wrong, or empty. */
    data class Outcome(val queued: Boolean, val said: String, val detail: String)

    enum class Reached { ADDED, NOT_YET, ASK_AGAIN }

    /** What is playing, and what follows it. */
    private class Place(val now: NowOn, val next: Next?) {

        /**
         * A song queued now lands behind everything: this is the last one, or what follows is in
         * the queue as well. Shuffled, an album's last song is not the last to be played.
         */
        val isOpen = next != null && (next.queued || next.songs.isEmpty() && !now.shuffled)
    }

    private val notes = AttemptLog(MAX_NOTES, "Spotify")

    fun attempts(): List<String> = notes.all()

    /** By its address where that is known, or by its names. */
    @Synchronized
    fun add(album: String, artist: String, uri: String? = null): Outcome = try {
        val record = if (uri == null) albums.find(album, artist) else albums.record(album, artist, uri)
        if (record == null) failed("Spotify does not have \"$album\" by $artist.") else place(record)
    } catch (e: SpotifyRefused) {
        failed(e.why)
    }

    private fun place(record: Record): Outcome {
        val place = where() ?: return failed(SpotifyApi.NOTHING_ON)
        val next = place.next
        return when {
            !place.now.playing -> failed("Spotify is paused. Press play there first.")
            next == null -> failed("Spotify is not playing an album, so there is no end of one to add this to.")
            next.songs.containsAll(record.songs) -> Outcome(true, "Already lined up", "")
            waiting.all().any { it.songs == record.songs } -> Outcome(true, WAITS, "")
            place.isOpen -> append(place, waiting.all() + record)
            place.now.shuffled -> failed("Shuffle is on in Spotify, so its album has no last song. Turn it off first.")
            store.read().addWhen == AddWhen.NOW -> startAgain(place, waiting.all() + record)
            else -> hold(record)
        }
    }

    /** The songs of the album are looked up once, and then what is playing is asked again: it has moved on. */
    private fun where(): Place? {
        var now = playing() ?: return null
        if (!albums.isKnown(now.from)) {
            albums.songs(now.from)
            now = playing() ?: return null
        }
        return Place(now, now.followedBy(albums.songs(now.from), store.read().freshAt(now.readAt).linedUp))
    }

    private fun playing(): NowOn? = NowOn.of(api.get("/me/player"), clock())

    /** The same second of the same song, with the rest of its album and then the records behind it. */
    private fun startAgain(place: Place, records: List<Record>): Outcome {
        val next = place.next?.songs.orEmpty() + records.flatMap { it.songs }
        val now = place.now
        val at = now.atMs + (clock() - now.readAt)
        val ending = now.lengthMs > 0 && now.lengthMs - at < ENDING_MS
        val songs = if (ending) next else listOf(now.song.uri) + next
        api.put(
            "/me/player/play",
            JSONObject().put("uris", JSONArray(songs)).put("position_ms", if (ending) 0L else at)
        )
        store.change { it.copy(linedUp = LinedUp(songs, at = clock()), waiting = emptyList()) }
        notes.note("${named(records)}: started again at ${at / 1000} s, with ${songs.size} songs")
        return Outcome(true, ADDED, "")
    }

    private fun hold(record: Record): Outcome {
        if (!listen()) return failed(CANNOT_HEAR)
        waiting.add(record)
        notes.note("${named(listOf(record))}: waits for the last song")
        return Outcome(true, WAITS, "")
    }

    /**
     * One song at a time, each after the last was taken, because their order is the record's.
     * What was waiting is taken along, and is not waited for again.
     */
    private fun append(place: Place, records: List<Record>): Outcome {
        val songs = records.flatMap { it.songs }
        var sent = 0
        var why = ""
        try {
            for (song in songs) {
                api.post("/me/player/queue?uri=" + urlEncode(song))
                sent++
            }
        } catch (e: SpotifyRefused) {
            if (sent == 0) throw e
            why = "Only $sent of ${songs.size} songs were added. ${e.why}"
        }
        val lined = listOf(place.now.song.uri) + place.next?.songs.orEmpty() + songs.take(sent)
        store.change { it.copy(linedUp = LinedUp(lined, queued = true, clock()), waiting = emptyList()) }
        notes.note("${named(records)}: queued $sent of ${songs.size} songs. $why".trim())
        return Outcome(true, if (why.isEmpty()) ADDED else "Added in part", why)
    }

    /**
     * Another song has started. Adds what is waiting if it is the last one.
     *
     * Spotify's server can be a few seconds behind the phone, so an answer about another song
     * than [title] is not believed, unless [believe] says to stop asking.
     */
    @Synchronized
    fun songStarted(title: String, believe: Boolean): Reached = try {
        val place = where()
        when {
            place == null -> Reached.ASK_AGAIN
            !believe && !isTitled(place.now, title) -> Reached.ASK_AGAIN
            !place.isOpen -> Reached.NOT_YET
            else -> {
                append(place, waiting.all())
                Reached.ADDED
            }
        }
    } catch (e: SpotifyRefused) {
        notes.note("the waiting records were not added: ${e.why}")
        Reached.ASK_AGAIN
    }

    private fun isTitled(now: NowOn, title: String): Boolean =
        title.isBlank() || Normalize.text(SoundQuality.strip(title)) == Normalize.text(now.title)

    private fun failed(why: String): Outcome {
        notes.note("gave up: $why")
        return Outcome(false, "", why)
    }

    private fun named(records: List<Record>) = records.joinToString { "${it.album} / ${it.artist}" }

    private companion object {
        const val MAX_NOTES = 8
        const val ADDED = "Added to the end"
        const val WAITS = "Waits for the last song"
        const val CANNOT_HEAR = "Android does not let this app see what the phone is playing, so it would not " +
            "know when the last song starts. Allow it, or choose Straight away in Settings → Spotify."

        /** So near its end a song would be over before Spotify had started it again. */
        const val ENDING_MS = 2_000
    }
}
