package com.musicd.sharecard.roon

import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Puts a record at the end of a Roon zone's queue, and does nothing else to it.
 *
 * Roon has no request for that. It is a walk through its browse screens: search, open
 * the albums, open the record, open its actions, choose Queue. [RoonRows] decides which
 * row is which; this only asks and reads.
 *
 * The shapes are the ones `node-roon-api-browse` documents. Most have not been seen on
 * a wire, so every step that stops says so in [attempts], with what Roon sent.
 */
class RoonBrowse(private val socket: () -> MooSocket?) {

    /** What happened, in words the page can show. */
    data class Outcome(val queued: Boolean, val detail: String)

    private val notes = AttemptLog(MAX_NOTES, TAG)

    /** The last few attempts and where each one ended, for /api/debug. */
    fun attempts(): List<String> = notes.all()

    /** Searches until one form of the names finds the record, and queues that. */
    fun queueAlbum(album: String, artist: String, zoneId: String): Outcome {
        val zone = ZoneRefIds.raw(zoneId)
        val what = "$artist \u2014 $album -> $zone"
        val moo = socket() ?: return fail(what, "not connected to Roon", "Not connected to Roon.")
        return try {
            var lastWhy = "nothing was tried"
            for (input in RoonSearch.queries(album, artist)) {
                val key = sessionKey()
                val found = findAlbum(moo, key, input, album, artist)
                if (found.row != null) {
                    val by = found.row.strOrNull("subtitle").orEmpty()
                    notes.note("$what -> \"$input\" matched ${found.row.str("title")} / $by")
                    return queueFrom(moo, key, found.row, zone, what)
                }
                notes.note("$what -> \"$input\": ${found.why}")
                lastWhy = found.why
            }
            Outcome(false, "That record is not in your Roon library. ($lastWhy)")
        } catch (e: Throwable) {
            // Throwable, because a class that fails to load throws an Error and this
            // runs on a request thread.
            val why = e.message ?: e.javaClass.simpleName
            fail(what, "threw: $why", "Roon would not take that request.")
        }
    }

    /** The row that is the record, or why this search did not lead to one. */
    private data class Found(val row: JSONObject?, val why: String)

    private fun findAlbum(
        moo: MooSocket,
        key: String,
        input: String,
        album: String,
        artist: String
    ): Found {
        val search = request(
            moo,
            JSONObject()
                .put("hierarchy", HIERARCHY)
                .put("input", input)
                .put("pop_all", true)
                .put("multi_session_key", key)
        )
        RoonRows.refused(search, expectList = true)
            ?.let { return Found(null, "search refused: $it ${raw(search)}") }
        val results = load(moo, key)

        // A search is usually grouped under headings. When it is not, the rows already
        // in hand may be the albums themselves.
        val heading = RoonRows.pickAlbumsHeading(results)
        val rows = if (heading == null) results else {
            val opened = request(moo, browseItem(heading, key))
            RoonRows.refused(opened, expectList = true)
                ?.let { return Found(null, "opening Albums refused: $it ${raw(opened)}") }
            load(moo, key)
        }

        RoonRows.pickAlbum(rows, album, artist)?.let { return Found(it, "matched") }
        return Found(null, "no row matched \"$album\" by \"$artist\" among: ${RoonRows.titles(rows)}")
    }

    /**
     * From the search's row to the Queue action.
     *
     * That row opens onto a screen holding the album once more, so the walk goes down
     * until it meets the album's actions, through a row only where it is plainly the
     * same record, and at most [MAX_DESCENT] levels: a walk with no end would hang the
     * request.
     *
     * The zone is named from the first step, because Roon offers the actions that suit
     * the zone it was given.
     */
    private fun queueFrom(
        moo: MooSocket,
        key: String,
        albumRow: JSONObject,
        zone: String,
        what: String
    ): Outcome {
        val actionList = when (val opened = openAlbum(moo, key, albumRow, zone, what)) {
            is Opened.Actions -> opened.row
            is Opened.Stopped -> return opened.outcome
        }

        val menu = request(moo, browseItem(actionList, key, zone))
        RoonRows.refused(menu, expectList = true)
            ?.let { return fail(what, "opening the actions: $it ${raw(menu)}", it) }
        val actions = load(moo, key)

        val queue = RoonRows.pickQueueAction(actions)
            ?: return fail(
                what,
                "no action titled exactly \"Queue\" among: ${RoonRows.titles(actions)}",
                "Roon offered no Queue action for that record."
            )

        // This answer has to be read too, or a refusal would be shown as a success.
        val done = request(moo, browseItem(queue, key, zone))
        RoonRows.refused(done, expectList = false)
            ?.let { return fail(what, "invoking Queue: $it ${raw(done)}", it) }

        notes.note("$what -> QUEUED${done.strOrNull("message")?.let { " ($it)" }.orEmpty()}")
        return Outcome(true, "Added to the end of the queue in Roon.")
    }

    /** How the walk down from a search result ended. */
    private sealed interface Opened {
        class Actions(val row: JSONObject) : Opened
        class Stopped(val outcome: Outcome) : Opened
    }

    private fun openAlbum(
        moo: MooSocket,
        key: String,
        albumRow: JSONObject,
        zone: String,
        what: String
    ): Opened {
        fun stopped(why: String, detail: String) = Opened.Stopped(fail(what, why, detail))
        var current = albumRow
        for (level in 1..MAX_DESCENT) {
            val opened = request(moo, browseItem(current, key, zone))
            RoonRows.refused(opened, expectList = true)
                ?.let { return stopped("opening level $level: $it ${raw(opened)}", it) }
            val screen = load(moo, key)
            RoonRows.pickActionList(screen)?.let { return Opened.Actions(it) }

            current = RoonRows.pickSameRecord(screen, current.str("title"))
                ?: return stopped(
                    "level $level has no action_list and nothing to open: ${RoonRows.titles(screen)}",
                    NO_ACTIONS
                )
            notes.note("$what -> level $level was a wrapper, opening ${current.str("title")}")
        }
        return stopped("no action_list within $MAX_DESCENT levels of the search result", NO_ACTIONS)
    }

    private fun fail(what: String, why: String, detail: String): Outcome {
        notes.note("$what -> $why")
        return Outcome(false, detail)
    }

    /** What Roon really sent, for when this app's reading of it is what is wrong. */
    private fun raw(reply: JSONObject): String = "<- " + reply.toString().take(400)

    // ------------------------------------------------------------ the wire

    /** Roon keeps the open screen under this key, so each search needs its own. */
    private fun sessionKey(): String = "sharecard-" + System.nanoTime().toString(36)

    private fun request(moo: MooSocket, body: JSONObject): JSONObject =
        JSONObject(moo.call(RoonServices.BROWSE, "browse", body).bodyText.orEmpty())

    private fun load(moo: MooSocket, key: String): JSONArray {
        val body = JSONObject()
            .put("hierarchy", HIERARCHY)
            .put("offset", 0)
            .put("count", PAGE)
            .put("multi_session_key", key)
        val answer = JSONObject(moo.call(RoonServices.BROWSE, "load", body).bodyText.orEmpty())
        return answer.optJSONArray("items") ?: JSONArray()
    }

    private fun browseItem(item: JSONObject, key: String, zone: String? = null): JSONObject {
        val body = JSONObject()
            .put("hierarchy", HIERARCHY)
            .put("item_key", item.str("item_key"))
            .put("multi_session_key", key)
        if (zone != null) body.put("zone_or_output_id", zone)
        return body
    }

    private companion object {
        const val TAG = "RoonBrowse"
        const val HIERARCHY = "search"
        const val MAX_NOTES = 12

        /** One level is what a real Core has been seen to need. */
        const val MAX_DESCENT = 3
        const val NO_ACTIONS = "Roon offered no actions for that record."

        /** How many rows to read of a list. */
        const val PAGE = 100
    }
}

/** Takes this app's prefix off a zone id, leaving the one Roon knows. */
internal object ZoneRefIds {
    fun raw(id: String): String = id.substringAfter(':', id)
}
