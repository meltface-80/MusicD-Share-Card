package com.musicd.sharecard.roon

import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Which row on a Roon screen is the one to open, and whether Roon refused a step.
 *
 * Everything the queue walk can get wrong is decided here, away from the socket. Where
 * two rows would do, none is taken: queueing nothing beats queueing the wrong record.
 */
internal object RoonRows {

    private const val ACTION_LIST = "action_list"

    /** How many rows [titles] names before it only counts. */
    private const val TITLES = 8

    /**
     * What Roon said when it said no, or null when the step went through.
     *
     * With [expectList] the step has to give rows to go on with. Any other answer means
     * the rows about to be read would be those of the screen before. The last step
     * gives none: Roon answers a performed action with a message.
     */
    fun refused(reply: JSONObject, expectList: Boolean): String? {
        val message = reply.strOrNull("message")?.trim().orEmpty()
        if (isTrue(reply.opt("is_error"))) return message.ifEmpty { "Roon refused that step." }
        if (!expectList) return null
        val action = reply.strOrNull("action")?.lowercase()
        if (action == "list") return null
        return message.ifEmpty { "Roon answered \"${action ?: "nothing"}\" where a list was expected." }
    }

    /** `optBoolean` would read the number 1 as false. */
    private fun isTrue(value: Any?): Boolean = when (value) {
        is Boolean -> value
        is Number -> value.toInt() != 0
        is String -> value.equals("true", ignoreCase = true) || value == "1"
        else -> false
    }

    /**
     * The "Albums" heading of a search result. It is a display string, so in another
     * language there may be none; then a single row can only be the one that is meant.
     */
    fun pickAlbumsHeading(items: JSONArray): JSONObject? {
        val rows = openable(items)
        return rows.firstOrNull { it.str("title").equals("Albums", ignoreCase = true) }
            ?: rows.singleOrNull()
    }

    /**
     * The row that really is this record: the title has to match, and the act has to be
     * named beside it, because Roon's search also returns other acts' records.
     *
     * A row that names nobody, as a box set or a soundtrack may, is taken on its title
     * alone when it is the only one. A row that names somebody else never is.
     */
    fun pickAlbum(items: JSONArray, album: String, artist: String): JSONObject? {
        val title = Normalize.stripEdition(album)
        val act = Normalize.primaryArtist(artist)
        val byTitle = openable(items).filter { isTitled(it, title) }
        return byTitle.firstOrNull { act.isBlank() || Normalize.mentions(it.str("subtitle"), act) }
            ?: byTitle.singleOrNull { it.str("subtitle").isBlank() }
    }

    /**
     * The one row on this screen that is the same record again.
     *
     * A search result opens onto a screen that holds only the album, and not onto the
     * album itself. A track list has no row named after the album, and a screen with
     * several records has more than one, so the walk ends at either.
     */
    fun pickSameRecord(items: JSONArray, title: String): JSONObject? {
        val want = Normalize.stripEdition(title)
        return openable(items).singleOrNull { !isActionList(it) && isTitled(it, want) }
    }

    /** The row that opens the album's actions, by its hint: the title differs by language. */
    fun pickActionList(items: JSONArray): JSONObject? = openable(items).firstOrNull(::isActionList)

    /**
     * The action titled exactly "Queue", and never any other.
     *
     * Roon's menu starts with Play Now, so taking the first action, or one that nearly
     * matches, would stop what somebody is listening to. In another language this finds
     * nothing, and the page opens the record in a streaming service instead.
     */
    fun pickQueueAction(items: JSONArray): JSONObject? =
        openable(items).firstOrNull { it.str("title").trim().equals("Queue", ignoreCase = true) }

    /** What a screen held, for the diagnostics. */
    fun titles(items: JSONArray): String {
        val rows = objects(items)
        if (rows.isEmpty()) return "no rows"
        return rows.take(TITLES).joinToString(", ") {
            val title = it.str("title").ifEmpty { "(untitled)" }
            val sub = it.strOrNull("subtitle").orEmpty()
            val hint = it.strOrNull("hint").orEmpty()
            title + (if (sub.isNotEmpty()) " / $sub" else "") + (if (hint.isNotEmpty()) " [$hint]" else "")
        } + (if (rows.size > TITLES) ", +${rows.size - TITLES} more" else "")
    }

    private fun isTitled(row: JSONObject, title: String): Boolean =
        Normalize.namesOverlap(Normalize.stripEdition(row.str("title")), title)

    private fun isActionList(row: JSONObject): Boolean =
        row.str("hint").equals(ACTION_LIST, ignoreCase = true)

    /** The rows that can be opened: a heading or a note among them has no key. */
    private fun openable(items: JSONArray): List<JSONObject> =
        objects(items).filter { it.strOrNull("item_key") != null }

    private fun objects(items: JSONArray): List<JSONObject> =
        (0 until items.length()).mapNotNull { items.optJSONObject(it) }
}
