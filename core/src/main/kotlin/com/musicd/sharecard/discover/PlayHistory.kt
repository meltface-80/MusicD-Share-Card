package com.musicd.sharecard.discover

import com.musicd.sharecard.Log
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.SoundQuality
import com.musicd.sharecard.str
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The acts this app has made a card for, which is what "based on your listening"
 * means on the Discover screen.
 *
 * It holds as little as it can: an act, their last album and when it was seen. No
 * tracks, no counts, no list of plays, because a record of what somebody listened
 * to and when is private. No route returns it and none writes it; only the card
 * path adds to it, after the card has been answered.
 */
interface PlayHistory {

    /** One act, and the last record of theirs this app drew. */
    data class Heard(val artist: String, val album: String, val seenAt: Long)

    /** Most recently seen first. */
    fun recent(limit: Int = LIMIT): List<Heard>

    /**
     * Remember a card that was drawn. One entry per act, not per record, so that a
     * house that plays six albums by one act does not crowd out everybody else.
     */
    fun remember(artist: String, album: String)

    companion object {
        /** How many acts are kept. The one heard longest ago goes first. */
        const val LIMIT = 60

        /** Kept in memory only, for the tests and for a host with no storage. */
        fun inMemory(): PlayHistory = object : PlayHistory {
            private val held = ArrayList<Heard>()
            override fun recent(limit: Int): List<Heard> =
                synchronized(held) { held.takeLast(limit).reversed() }
            override fun remember(artist: String, album: String) {
                synchronized(held) { fold(held, artist, album, System.currentTimeMillis()) }
            }
        }

        /**
         * Adds an act or moves them to the end, and drops the oldest over [LIMIT].
         * Both implementations use it, so there is one meaning of "remember".
         */
        internal fun fold(into: MutableList<Heard>, artist: String, album: String, now: Long) {
            val act = artist.trim()
            if (act.isEmpty()) return
            val key = Normalize.text(act)
            if (key.isEmpty()) return
            into.removeAll { Normalize.text(it.artist) == key }
            into += Heard(act, album.trim(), now)
            while (into.size > LIMIT) into.removeAt(0)
        }
    }
}

/**
 * [PlayHistory] as one small JSON file, held in memory after the first read.
 *
 * A file that cannot be read or written costs the history and never the app.
 */
class FilePlayHistory(private val file: File) : PlayHistory {

    private val lock = Any()

    @Volatile
    private var held: MutableList<PlayHistory.Heard>? = null

    override fun recent(limit: Int): List<PlayHistory.Heard> =
        synchronized(lock) { load().takeLast(limit).reversed() }

    override fun remember(artist: String, album: String) {
        synchronized(lock) {
            val list = load()
            val before = list.toList()
            PlayHistory.fold(list, artist, album, System.currentTimeMillis())
            // The same record drawn again, by a refresh, is not worth a write.
            if (before.size == list.size && before.lastOrNull()?.artist == list.lastOrNull()?.artist &&
                before.lastOrNull()?.album == list.lastOrNull()?.album
            ) return
            save(list)
        }
    }

    private fun load(): MutableList<PlayHistory.Heard> {
        held?.let { return it }
        val list = try {
            if (!file.isFile) ArrayList()
            else {
                val rows = JSONArray(file.readText())
                val out = ArrayList<PlayHistory.Heard>(rows.length())
                for (i in 0 until rows.length()) {
                    val row = rows.optJSONObject(i) ?: continue
                    val artist = row.str("artist")
                    if (artist.isBlank()) continue
                    // Written before the sound quality was taken off a name.
                    val act = SoundQuality.strip(artist)
                    PlayHistory.fold(out, act, SoundQuality.strip(row.str("album")), row.optLong("seenAt"))
                }
                out
            }
        } catch (t: Throwable) {
            Log.w(TAG, "could not read ${file.name}, starting empty: $t")
            ArrayList()
        }
        held = list
        return list
    }

    /** Written beside the file and moved into place, so a kill halfway leaves the old one. */
    private fun save(list: List<PlayHistory.Heard>) {
        try {
            file.parentFile?.mkdirs()
            val rows = JSONArray()
            for (h in list) {
                rows.put(
                    JSONObject().put("artist", h.artist).put("album", h.album)
                        .put("seenAt", h.seenAt)
                )
            }
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(rows.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(rows.toString())
                tmp.delete()
            }
        } catch (t: Throwable) {
            // What was heard still counts until the app restarts.
            Log.w(TAG, "could not write ${file.name}: $t")
        }
    }

    private companion object {
        const val TAG = "PlayHistory"
    }
}
