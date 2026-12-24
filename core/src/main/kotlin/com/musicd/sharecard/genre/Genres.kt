package com.musicd.sharecard.genre

import com.musicd.sharecard.library.Normalize
import java.util.concurrent.ConcurrentHashMap

/** One broad kind of music, with the styles it opens to. [key] is its name between the page and here. */
data class Genre(val key: String, val title: String, val styles: List<String>)

/** Where one tag belongs: a genre, and the style of it when the tag says as much. */
data class Place(val genre: Genre, val style: String?)

/**
 * The genres Discover can be narrowed to, and the place of any tag among them.
 *
 * The fifteen genres and the words that lead to them are Mandarin's, so a record is
 * the same kind of music in both apps. The styles are MusicBrainz's names, because
 * its tags are what a record is judged by.
 */
object Genres {

    val ALL: List<Genre> = GENRE_STYLES.map { (key, title, styles) ->
        Genre(key, title, styles.split(",").map { it.trim() })
    }

    private val byKey = ALL.associateBy { it.key }

    /** Every name as it is written in the table, folded. */
    private val byName: Map<String, Place> = buildMap {
        for (genre in ALL) for (style in genre.styles) put(fold(style), Place(genre, style))
        for (genre in ALL) put(fold(genre.title), Place(genre, null))
    }

    fun genre(key: String): Genre? = byKey[key]

    /** The style of [genre] called [name], spelled as the table has it. */
    fun style(genre: Genre, name: String): String? = genre.styles.firstOrNull { fold(it) == fold(name) }

    /**
     * Where [tag] belongs, or null for one that is no kind of music ("british", "2026").
     *
     * A name in the table is that. Anything else goes to the first genre whose words
     * it has, and there to the longest style it contains: "melodic techno" is Techno.
     */
    fun place(tag: String): Place? {
        placed[tag]?.let { return it.place }
        if (placed.size > MOST_PLACED) placed.clear()
        return find(tag).also { placed[tag] = Found(it) }
    }

    /** A library has a few hundred tags, each on hundreds of its albums. */
    private class Found(val place: Place?)
    private val placed = ConcurrentHashMap<String, Found>()
    private const val MOST_PLACED = 5000

    private fun find(tag: String): Place? {
        val words = fold(tag)
        byName[words]?.let { return it }
        val genre = GENRE_WORDS.firstOrNull { it.second.containsMatchIn(words) }?.let { byKey[it.first] }
            ?: return null
        val style = genre.styles.filter { " $words ".contains(" ${fold(it)} ") }.maxByOrNull { it.length }
        return Place(genre, style)
    }

    /**
     * Everywhere a record with these [tags] belongs. "Rock" beside "hard rock" says nothing more,
     * so a genre is dropped where a style of it is.
     */
    fun places(tags: List<String>): List<Place> {
        val places = tags.mapNotNull(::place).distinct()
        val styled = places.filter { it.style != null }.map { it.genre }.toSet()
        return places.filter { it.style != null || it.genre !in styled }
    }

    /**
     * The one genre a record is filed under, from its tags and how many people chose
     * each: where the most chosen one belongs. Of two chosen as often, the genre more
     * people chose in all.
     */
    fun parent(votes: List<Pair<String, Int>>): Genre? {
        val placed = votes.mapNotNull { (tag, count) -> place(tag)?.genre?.let { it to count } }
        val most = placed.maxOfOrNull { it.second } ?: return null
        return placed.filter { it.second == most }.map { it.first }.distinct()
            .maxByOrNull { genre -> placed.filter { it.first == genre }.sumOf { it.second } }
    }

    /**
     * What to search MusicBrainz's tags for to find [genre]. A tag is matched by its
     * words, so "rock" finds "hard rock" and only the styles without it are added.
     */
    fun searchTerms(genre: Genre): List<String> {
        val name = genre.search
        return listOf(name) + genre.styles.map(::fold).filter { !" $it ".contains(" $name ") }
    }

    private val Genre.search: String
        get() = when (key) {
            "alt" -> "alternative"
            "soul" -> "soul"
            "film" -> "soundtrack"
            else -> fold(title)
        }

    /** "R&B" and "Drum & Bass" are written with "and" as often as not. */
    internal fun fold(name: String): String = Normalize.text(name.replace("&", " and "))
}
