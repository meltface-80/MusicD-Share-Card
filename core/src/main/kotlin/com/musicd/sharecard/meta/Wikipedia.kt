package com.musicd.sharecard.meta

import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull

/** What Wikipedia says about a record, and about the act that made it. */
internal class Wikipedia(
    private val host: JsonHost,
    private val base: String,
    private val note: (String) -> Unit
) {

    private class Summary(val extract: String, val image: String?)

    /** Every refusal is noted: a missing write-up is silent on the card. */
    fun album(title: String, artist: String): Metadata.Bio? {
        if (title.isBlank()) return null
        val query = "$title $artist album"
        val pages = search(query)
        if (pages.isEmpty()) {
            note("\"$query\" -> nothing came back")
            return null
        }
        // The title alone first, so a page that cannot be it costs no request.
        for (page in pages.filter { Normalize.namesOverlap(it, title) }) {
            val summary = summary(page)
            if (summary == null) {
                note("\"$page\" has no readable summary")
            } else if (!albumArticleFits(page, summary.extract, title, artist)) {
                note("\"$page\" is not about a record by ${artist.ifBlank { "the artist" }}")
            } else {
                note("\"$title\" -> $page")
                return bio(page, summary)
            }
        }
        note("no article matched \"$title\" in ${pages.joinToString()}")
        return null
    }

    /** [albumTitle] leads the search, because it tells two acts of one name apart. */
    fun artist(artist: String, albumTitle: String): Metadata.Bio? {
        if (artist.isBlank()) return null
        val queries = listOfNotNull(
            "$artist $albumTitle album".takeIf { albumTitle.isNotBlank() },
            "$artist band musician"
        )
        for (query in queries) {
            for (page in search(query)) {
                // A stranger's biography is worse than none.
                if (!Normalize.namesOverlap(page, artist)) continue
                return bio(page, summary(page) ?: continue)
            }
        }
        return null
    }

    private fun bio(page: String, summary: Summary) = Metadata.Bio(
        summary.extract, "Wikipedia", "$base/wiki/" + urlEncode(page.replace(' ', '_')), summary.image
    )

    private fun search(query: String): List<String> {
        val json = host.get(
            "/w/api.php?action=query&list=search&srsearch=${urlEncode(query)}&srlimit=5&format=json"
        )
        val hits = json?.optJSONObject("query")?.optJSONArray("search") ?: return emptyList()
        return (0 until hits.length()).mapNotNull { hits.optJSONObject(it)?.strOrNull("title") }
    }

    private fun summary(page: String): Summary? {
        val json = host.get("/api/rest_v1/page/summary/" + urlEncode(page.replace(' ', '_')))
        if (json == null || json.str("type") == "disambiguation") return null
        val extract = json.str("extract").takeIf { it.length > SHORTEST } ?: return null
        // The thumbnail and not the original, which can be a scan of many megabytes.
        return Summary(extract, json.optJSONObject("thumbnail")?.strOrNull("source"))
    }

    private companion object {
        /** Anything shorter is a stub, not a write-up. */
        const val SHORTEST = 40
    }
}

/**
 * Is this article about this record, by this act.
 *
 * The page's title cannot settle it: "Cult" by To/Die/For matches "Cult of
 * Static", which is by Static-X. An album article names the act in its first
 * sentence, so that is read as well. A spelling the article does not carry costs
 * the write-up, and a missing one is better than one about another record.
 */
internal fun albumArticleFits(page: String, extract: String, title: String, artist: String): Boolean =
    Normalize.namesOverlap(page, title) && !isAboutTheAct(page, artist) &&
        (artist.isBlank() || Normalize.mentions(extract, artist) || Normalize.mentions(page, artist))

/**
 * The page of the act and not of the record named after it: "Iron Maiden" is the band and
 * "Iron Maiden (album)" the album.
 */
private fun isAboutTheAct(page: String, artist: String): Boolean =
    ACT_PAGE.containsMatchIn(page) || (artist.isNotBlank() && Normalize.text(page) == Normalize.text(artist))

private val ACT_PAGE = Regex("""\((?:[^()]* )?(?:band|group|duo|musician|singer|rapper)\)$""")
