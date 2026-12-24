package com.musicd.sharecard.genre

import com.musicd.sharecard.library.interleave

/**
 * What somebody wants Discover narrowed to. Each choice is a genre ("jazz") or one style of
 * it ("alt:Shoegaze"), to have or to leave out, and [years] is when a record may be from.
 *
 * A style without a choice of its own goes with its genre, so Alt. & Indie without Emo is
 * two choices and not twenty-six.
 */
data class Focus(
    val with: Set<String> = emptySet(),
    val without: Set<String> = emptySet(),
    val years: Years = Years.ANY
) {

    val isEmpty: Boolean get() = with.isEmpty() && without.isEmpty() && years.isAny

    private enum class Choice { WITH, WITHOUT }

    private fun chosen(token: String): Choice? = when (token) {
        in without -> Choice.WITHOUT
        in with -> Choice.WITH
        else -> null
    }

    /**
     * Whether a record with these [tags] belongs on the screen.
     *
     * Anything left out keeps a record away, whatever else it is. A style chosen from a genre
     * that is left out is the exception to it: no Alt. & Indie but Shoegaze is a real wish.
     * A record nobody has tagged cannot be said to be what was asked for, but it cannot be
     * said to be what was refused either.
     */
    fun admits(tags: List<String>): Boolean {
        val places = placesOf(tags)
        val exceptions = places.filter { it.own() == Choice.WITH }.map { it.genre }.toSet()
        val choices = places.map { place ->
            place.own() ?: chosen(place.genre.key).takeUnless { it == Choice.WITHOUT && place.genre in exceptions }
        }
        return when {
            Choice.WITHOUT in choices -> false
            Choice.WITH in choices -> true
            else -> with.isEmpty()
        }
    }

    /** What to call the genre that let a record with these [tags] in. */
    fun nameFor(tags: List<String>): String? =
        placesOf(tags).firstOrNull { with.isEmpty() || (it.own() ?: chosen(it.genre.key)) == Choice.WITH }
            ?.let { it.style ?: it.genre.title }

    /** The words to search tags for, to find what was asked for and little else. */
    fun searchTerms(): List<String> = with.flatMap { token ->
        val genre = Genres.genre(token.substringBefore(':')) ?: return@flatMap emptyList()
        if (':' in token) listOf(Genres.fold(token.substringAfter(':'))) else Genres.searchTerms(genre)
    }.distinct()

    /**
     * The styles asked for, by name, one from each choice in turn. A whole genre is all of its
     * styles but the ones left out, and [turn] is where among them to begin. With no genre
     * asked for, it is every genre but the ones left out.
     */
    fun styles(turn: Int = 0): List<String> = interleave(
        with.ifEmpty(::everyGenre).sorted().rotated(turn).mapNotNull { token ->
            val genre = Genres.genre(token.substringBefore(':')) ?: return@mapNotNull null
            if (':' in token) listOf(token.substringAfter(':'))
            else genre.styles.filter { chosen(genre.key + ":" + it) != Choice.WITHOUT }.rotated(turn * STRIDE)
        }
    ).distinct()

    private fun everyGenre(): Set<String> =
        if (isEmpty) emptySet() else Genres.ALL.map { it.key }.filter { it !in without }.toSet()

    /** The same for the same choices, whatever order they were made in. */
    val key: String
        get() = with.sorted().joinToString(",") + "/" + without.sorted().joinToString(",") +
            if (years.isAny) "" else "/${years.from ?: ""}-${years.to ?: ""}"

    private fun Place.own(): Choice? = style?.let { chosen(genre.key + ":" + it) }

    /** "Rock" beside "hard rock" says nothing more, so a genre is dropped where a style of it is. */
    private fun placesOf(tags: List<String>): List<Place> {
        val places = tags.mapNotNull(Genres::place).distinct()
        val styled = places.filter { it.style != null }.map { it.genre }.toSet()
        return places.filter { it.style != null || it.genre !in styled }
    }

    companion object {
        val NONE = Focus()

        /** Seven goes into the size of no genre, so every style of it gets a turn. */
        private const val STRIDE = 7

        private fun <T> List<T>.rotated(by: Int): List<T> =
            if (isEmpty()) this else by.mod(size).let { drop(it) + take(it) }

        /** From the page's two lists and two decades. A name this version does not know is passed over. */
        fun parse(with: String?, without: String?, from: String? = null, to: String? = null) =
            Focus(tokens(with), tokens(without), Years.parse(from, to))

        private fun tokens(list: String?): Set<String> = list.orEmpty().split(",").mapNotNull { token ->
            val genre = Genres.genre(token.substringBefore(':').trim()) ?: return@mapNotNull null
            if (':' !in token) genre.key
            else Genres.style(genre, token.substringAfter(':'))?.let { genre.key + ":" + it }
        }.toSet()
    }
}
