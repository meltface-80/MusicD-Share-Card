package com.musicd.sharecard.meta

import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import org.json.JSONObject
import java.util.Locale

/** When a record came out, what kind of music it is and which act made it. */
internal class MusicBrainz(private val host: JsonHost, private val note: (String) -> Unit) {

    /**
     * What a search answers. [released] is as precise as is known: "1991-09-23",
     * "1991-09" or "1991". [group] is the id of the record itself.
     */
    data class Release(
        val released: String? = null,
        val artistMbid: String? = null,
        val group: String? = null
    ) {
        val year: Int? get() = released?.take(4)?.toIntOrNull()
    }

    /**
     * The record first, and its pressings only if that finds no date.
     *
     * A release group is the record itself, with the day it first came out. A
     * release is one pressing of it: a search returns an arbitrary five, and the
     * original is routinely not among them, which is how a 1972 album was once
     * drawn as 2003. The group is asked for by its plain name, since services
     * sell "(Deluxe Edition)" and MusicBrainz does not file it under that.
     */
    fun release(title: String, artist: String): Release {
        if (title.isBlank()) return Release()
        val group = searchGroups(Normalize.stripEdition(title), artist)
        if (group.released != null && group.artistMbid != null) return group
        val pressings = searchPressings(title, artist)
        return Release(
            group.released ?: pressings.released,
            group.artistMbid ?: pressings.artistMbid,
            group.group
        )
    }

    /** What kind of music the record is, the most agreed-on first. */
    fun genres(group: String): List<String> {
        val json = host.get("/ws/2/release-group/${urlEncode(group)}?inc=genres&fmt=json") ?: return emptyList()
        return readGenres(json).also { note("genres: ${it.joinToString().ifEmpty { "none given" }}") }
    }

    private fun query(what: String, title: String, artist: String): String {
        fun quoted(s: String) = "\"" + s.replace("\"", "\\\"") + "\""
        val act = if (artist.isBlank()) "" else " AND artist:" + quoted(artist)
        return urlEncode("$what:" + quoted(title) + act)
    }

    private fun searchGroups(title: String, artist: String): Release {
        val json = host.get(
            "/ws/2/release-group/?query=${query("releasegroup", title, artist)}&fmt=json&limit=$GROUPS"
        ) ?: return Release()
        val found = readGroups(json, title, artist)
        note(
            if (found.released == null) "no release group dated \"$title\" by ${artist.ifBlank { "anyone" }}"
            else "\"$title\" first released ${found.released} (release group)"
        )
        return found
    }

    private fun searchPressings(title: String, artist: String): Release {
        val json = host.get(
            "/ws/2/release/?query=${query("release", title, artist)}&fmt=json&limit=$PRESSINGS"
        ) ?: return Release()
        val found = readPressings(json, artist)
        note(
            if (found.released == null) "nothing found for \"$title\""
            else "fell back to pressings for \"$title\" -> ${found.released}, a year only"
        )
        return found
    }

    /**
     * The search is ordered by how well the words match, so the first row may be
     * a twofer that merely contains the title: the names have to overlap. Among
     * those, exactly this name comes first, and an album before the single named
     * after it, which came out weeks earlier. Both are preferences, because
     * sometimes a single is all there is.
     */
    private fun readGroups(json: JSONObject, title: String, artist: String): Release {
        val groups = json.optJSONArray("release-groups") ?: return Release()
        val wanted = Normalize.text(title)
        val matches = (0 until groups.length()).mapNotNull { groups.optJSONObject(it) }
            .filter { it.optInt("score", 0) >= GOOD_SCORE }
            .filter { Normalize.namesOverlap(it.str("title"), title) }
            .sortedWith(
                compareByDescending<JSONObject> { Normalize.text(it.str("title")) == wanted }
                    .thenByDescending { it.str("primary-type").equals("Album", ignoreCase = true) }
            )
        return Release(
            matches.firstNotNullOfOrNull { dateOf(it.str("first-release-date")) },
            matches.firstNotNullOfOrNull { artistMbidOf(it, artist) },
            matches.firstNotNullOfOrNull { it.strOrNull("id") }
        )
    }

    /** Only the year: the day on a pressing is the day that pressing came out. */
    private fun readPressings(json: JSONObject, artist: String): Release {
        val rows = json.optJSONArray("releases") ?: return Release()
        val good = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
            .filter { it.optInt("score", 0) >= GOOD_SCORE }
        return Release(
            good.mapNotNull { yearOf(it.str("date")) }.minOrNull()?.toString(),
            good.firstNotNullOfOrNull { artistMbidOf(it, artist) }
        )
    }

    private fun readGenres(json: JSONObject): List<String> {
        val rows = json.optJSONArray("genres") ?: return emptyList()
        return (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
            .sortedByDescending { it.optInt("count", 0) }
            .mapNotNull { it.strOrNull("name") }
            .map(::titleCase)
            .take(MAX_GENRES)
    }

    /**
     * The id of the act the player named, and of nobody else: a wrong one would
     * fill "If you like this" with acts similar to a stranger.
     */
    private fun artistMbidOf(row: JSONObject, artist: String): String? {
        val credits = row.optJSONArray("artist-credit") ?: return null
        return (0 until credits.length())
            .mapNotNull { credits.optJSONObject(it)?.optJSONObject("artist") }
            .filter { artist.isBlank() || Normalize.namesOverlap(it.str("name"), artist) }
            .firstNotNullOfOrNull { it.strOrNull("id") }
    }

    private fun yearOf(date: String): Int? = date.take(4).toIntOrNull()?.takeIf { it in YEARS }

    /** As far as the date holds up: a part that is not one ends it there. */
    private fun dateOf(raw: String): String? {
        val year = yearOf(raw) ?: return null
        val parts = raw.trim().split("-")
        val month = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..12 } ?: return "$year"
        val upToMonth = "$year-" + month.toString().padStart(2, '0')
        val day = parts.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1..31 } ?: return upToMonth
        return "$upToMonth-" + day.toString().padStart(2, '0')
    }

    companion object {
        /** Below this the match is a different record that shares a word. */
        private const val GOOD_SCORE = 70

        /** Every record that shares a title, the single and the live one included. */
        private const val GROUPS = 25
        private const val PRESSINGS = 5
        private const val MAX_GENRES = 4
        private val YEARS = 1880..2100

        /** "alternative rock" as a card writes it; "r&b" and "uk garage" are initials. */
        internal fun titleCase(genre: String): String =
            Regex("[^ /-]+").replace(genre) { word ->
                if (word.value in INITIALS) word.value.uppercase(Locale.ROOT)
                else word.value.replaceFirstChar { it.titlecase(Locale.ROOT) }
            }

        private val INITIALS = setOf("r&b", "uk", "edm", "idm", "ebm", "mpb", "aor", "nwobhm")
    }
}
