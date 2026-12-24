package com.musicd.sharecard.lms

import com.musicd.sharecard.Log
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.strOrNull
import org.json.JSONObject

/**
 * Puts a suggested record on the end of a Lyrion player's playlist, in two calls:
 *
 *   ["albums", 0, N, "search:<terms>", "tags:la"]
 *   [<player>, ["playlistcontrol", "cmd:add", "album_id:<id>"]]
 *
 * `cmd:add` appends. `cmd:load` would replace what somebody is listening to, so
 * it must never be sent from here.
 *
 * The hard part is the matching. A suggestion is spelled the way Deezer sells it
 * ("Ignition (2008 Remaster)") and a library the way its owner does, so both
 * sides are folded first. No match is better than the wrong record in a queue.
 */
class LmsQueue(
    private val client: LmsClient,
    /** The base URL of the server that answered discovery, if any has. */
    private val server: () -> String?
) {

    /** Queued or not, and why. */
    data class Outcome(val queued: Boolean, val detail: String)

    fun queueAlbum(album: String, artist: String, playerId: String): Outcome {
        if (album.isBlank()) return fail("no album named")
        val base = server() ?: return fail("no Lyrion server has answered")
        val player = playerId.ifBlank { return fail("no player named") }

        // Most specific first, stopping at the first that matches, so an
        // ordinary hit costs one request.
        for (terms in searchTerms(album, artist)) {
            val reply = client.request(base, "", listOf("albums", 0, SEARCH_ROWS, "search:$terms", "tags:$TAGS"))
            if (reply == null) {
                note("\"$terms\" -> the server did not answer the search")
                continue
            }
            val rows = LmsQueue.rows(reply)
            val id = pickAlbum(rows, album, artist)
            if (id == null) {
                note("\"$terms\" -> no match in ${rows.size} row(s): " + describe(rows))
                continue
            }
            note("\"$terms\" -> album_id $id")
            return append(base, player, id)
        }
        return fail("not in your Lyrion library, or not under that name")
    }

    /**
     * Appends, and reads the reply: `count` is how many tracks went in. Anything
     * but a positive number is a failure and is reported as one.
     */
    private fun append(base: String, player: String, albumId: String): Outcome {
        val reply = client.request(base, player, listOf("playlistcontrol", "cmd:add", "album_id:$albumId"))
        if (reply == null) {
            return fail("the server did not answer playlistcontrol for album_id $albumId")
        }
        val added = count(reply)
        if (added <= 0) {
            return fail("the server added nothing for album_id $albumId: $reply")
        }
        note("queued album_id $albumId ($added track(s))")
        return Outcome(true, if (added == 1) "Added 1 track to the queue" else "Added $added tracks to the queue")
    }

    // --------------------------------------------------------- diagnostics

    /** The last few attempts, for /api/debug. */
    fun attempts(): List<String> = synchronized(notes) { notes.toList() }

    private val notes = ArrayList<String>()

    private fun note(line: String) {
        Log.i(TAG, line)
        synchronized(notes) {
            notes += line
            while (notes.size > MAX_NOTES) notes.removeAt(0)
        }
    }

    private fun fail(why: String): Outcome {
        note("gave up: $why")
        return Outcome(false, why)
    }

    private fun describe(rows: List<JSONObject>): String =
        rows.take(4).joinToString("; ") {
            (it.strOrNull("album") ?: "?") + " / " + (it.strOrNull("artist") ?: "—")
        }.ifEmpty { "none" }

    internal companion object {
        private const val TAG = "LmsQueue"
        private const val MAX_NOTES = 8

        /** Enough rows to find a common title among its namesakes. */
        const val SEARCH_ROWS = 20

        /**
         * `l` is the album title and `a` the artist. Without `a` every row would
         * look like one that names nobody, and be matched on its title alone.
         */
        const val TAGS = "la"

        /** What to search for, most specific first, with editions and guests off. */
        internal fun searchTerms(album: String, artist: String): List<String> {
            val plainAlbum = Normalize.stripEdition(album).trim()
            val act = Normalize.primaryArtist(artist).trim()
            return listOf(
                if (act.isNotEmpty()) "$act $plainAlbum" else plainAlbum,
                plainAlbum,
                if (artist.isNotBlank()) "$artist $album" else album
            ).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        }

        /** The rows of a reply. Lenient: the key has moved before. */
        internal fun rows(reply: JSONObject): List<JSONObject> {
            val loop = reply.optJSONArray("albums_loop") ?: reply.optJSONArray("titles_loop")
                ?: return emptyList()
            val out = ArrayList<JSONObject>(loop.length())
            for (i in 0 until loop.length()) loop.optJSONObject(i)?.let(out::add)
            return out
        }

        /**
         * The one row that is this record, or null.
         *
         * Title and artist must both match where the row names an artist. A row
         * that names nobody (box sets, soundtracks) is matched on its title, and
         * only when it is the sole candidate.
         */
        internal fun pickAlbum(rows: List<JSONObject>, album: String, artist: String): String? {
            val named = ArrayList<String>()
            val anonymous = ArrayList<String>()
            for (row in rows) {
                val id = row.strOrNull("id") ?: continue
                val title = row.strOrNull("album") ?: continue
                if (!titlesMatch(title, album)) continue
                val act = row.strOrNull("artist")
                if (act.isNullOrBlank()) {
                    anonymous += id
                } else if (artist.isNotBlank() && actsMatch(act, artist)) {
                    named += id
                } else if (artist.isBlank()) {
                    // No artist was asked for, so there is nothing to contradict.
                    anonymous += id
                }
            }
            named.firstOrNull()?.let { return it }
            return anonymous.singleOrNull()
        }

        private fun titlesMatch(rowTitle: String, wanted: String): Boolean =
            Normalize.namesOverlap(Normalize.stripEdition(wanted), Normalize.stripEdition(rowTitle))

        private fun actsMatch(rowArtist: String, wanted: String): Boolean =
            Normalize.namesOverlap(Normalize.primaryArtist(wanted), Normalize.primaryArtist(rowArtist))

        /**
         * How many tracks the server says it added. Lyrion often writes numbers
         * as strings; one that cannot be read counts as zero, so it fails.
         */
        internal fun count(reply: JSONObject): Int = when (val raw = reply.opt("count")) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull() ?: 0
            else -> 0
        }
    }
}
