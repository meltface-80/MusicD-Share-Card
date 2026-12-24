package com.musicd.sharecard.spotify

import com.musicd.sharecard.Log
import com.musicd.sharecard.device.SongWatch
import com.musicd.sharecard.spotify.SpotifyQueue.Reached
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/** The records that wait for the last song. */
internal class Waiting(private val store: SpotifyStore, private val clock: () -> Long = System::currentTimeMillis) {

    fun all(): List<Record> = store.read().freshAt(clock()).waiting

    fun add(record: Record) {
        val kept = all()
        store.change { it.copy(waiting = kept + record.copy(askedAt = clock())) }
    }

    fun clear() {
        store.change { it.copy(waiting = emptyList()) }
    }
}

/**
 * Hears each song start while a record is waiting, and has the queue asked whether that is the
 * last one. With nothing waiting it does not listen.
 */
internal class LastSong(
    private val watch: SongWatch,
    private val waiting: Waiting,
    /** Runs something a little later, one at a time. */
    private val later: (Long, () -> Unit) -> Unit,
    private val songStarted: (title: String, believe: Boolean) -> Reached
) {

    private var hearing: Closeable? = null
    private val asked = AtomicBoolean(false)

    @Volatile
    private var title = ""

    /** Goes on with what was waiting when the app was last closed. */
    fun start() {
        if (waiting.all().isNotEmpty() && !listen()) Log.w(TAG, "records are waiting, and no song can be heard")
    }

    @Synchronized
    fun listen(): Boolean {
        if (hearing == null) hearing = watch.start(APP, ::heard)
        return hearing != null
    }

    @Synchronized
    fun stop() {
        hearing?.close()
        hearing = null
    }

    /** One song is told several times over, as its cover and its length arrive. */
    private fun heard(song: String) {
        title = song
        if (asked.compareAndSet(false, true)) later(SETTLE_MS) { ask(TRIES) }
    }

    private fun ask(tries: Int) {
        asked.set(false)
        if (waiting.all().isEmpty()) return stop()
        when (songStarted(title, tries == 1)) {
            Reached.ADDED -> stop()
            Reached.NOT_YET -> Unit
            Reached.ASK_AGAIN -> if (tries > 1) later(AGAIN_MS) { ask(tries - 1) }
        }
    }

    private companion object {
        const val TAG = "Spotify"

        /** What Android calls the Spotify app. */
        const val APP = "com.spotify.music"

        const val SETTLE_MS = 2_000L
        const val AGAIN_MS = 5_000L
        const val TRIES = 4
    }
}
