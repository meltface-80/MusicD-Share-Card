package com.musicd.sharecard.discover

import com.musicd.sharecard.discover.StylePlaylists.Filed
import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.atOnce
import com.musicd.sharecard.library.interleave
import com.musicd.sharecard.library.recordKey

/**
 * Records from any year that are of the genres somebody chose. [StylePlaylists] proposes them
 * and MusicBrainz's tags have the last word.
 */
internal class Catalogue(private val playlists: StylePlaylists, private val genres: GenreLookup) {

    /** [whole] is false when some of them could not be asked about. */
    data class Shelf(val picks: List<NewMusic.Pick>, val whole: Boolean = true)

    /**
     * What [focus] asks for, each style in turn, without what [skip] turns away. [turn] moves
     * a whole genre on to its next styles, and [last] sends a record to the back of its style.
     * [year] is this one.
     *
     * It comes in helpings, each looked for when it is asked for: first the best of a few styles,
     * then of the next few, and then the rest of them all. Each is one question to MusicBrainz,
     * and when that is not answered there are no more.
     */
    fun picks(
        focus: Focus, turn: Int, year: Int, skip: (Filed) -> Boolean, last: (Filed) -> Boolean
    ): Sequence<Shelf> = sequence {
        val rest = ArrayList<List<Pair<String, Filed>>>()
        for (some in places(focus.styles(turn), focus.years.decades(year), turn).take(PLACES).chunked(PLACES_AT_ONCE)) {
            val filed = filedUnder(some, focus, skip, last)
            rest += filed.drop(CHECKED)
            if (!tell(checked(focus, filed.take(CHECKED)))) return@sequence
        }
        for (some in interleave(rest).chunked(CHECKED).take(MORE)) {
            if (!tell(checked(focus, some))) return@sequence
        }
    }

    /** Hands [shelf] over, and answers whether to go on. */
    private suspend fun SequenceScope<Shelf>.tell(shelf: Shelf): Boolean {
        yield(shelf)
        return shelf.whole
    }

    /** What is in the playlists of these [places], a record from each in turn, with the style it was under. */
    private fun filedUnder(
        places: List<Pair<String, Int?>>, focus: Focus, skip: (Filed) -> Boolean, last: (Filed) -> Boolean
    ): List<Pair<String, Filed>> {
        val kept = atOnce(places.map { (style, decade) -> { playlists.of(style, decade) } })
            .map { it.getOrDefault(emptyList()) }
        return interleave(
            places.zip(kept) { (style, _), records ->
                // An act's best known record may be from another decade than the one asked for.
                records.filterNot(skip).sortedBy(last)
                    .distinctBy { if (focus.years.isAny) Normalize.act(it.artist) else it }.map { style to it }
            }
        ).distinctBy { (_, it) -> recordKey(it.artist, it.album) }
    }

    /** Those of [filed] that are what was asked for. */
    private fun checked(focus: Focus, filed: List<Pair<String, Filed>>): Shelf {
        // The people who made the playlists stand in for the tags of an act, and are no question.
        val known = genres.of(filed.map { (_, it) -> it.artist to it.album }, byAct = false)
        val picks = filed.mapNotNull { (style, it) -> pick(focus, style, it, known[recordKey(it.artist, it.album)]) }
        return Shelf(picks, whole = filed.all { (_, it) -> recordKey(it.artist, it.album) in known })
    }

    /** Each style in one decade, then each in another, so that a few places are some of everything. */
    private fun places(styles: List<String>, decades: List<Int>, turn: Int): List<Pair<String, Int?>> =
        if (decades.isEmpty()) styles.map { it to null }
        else decades.indices.flatMap { round ->
            styles.mapIndexed { at, style -> style to decades[(at + round + turn).mod(decades.size)] }
        }

    private fun pick(focus: Focus, style: String, filed: Filed, known: GenreLookup.Known?): NewMusic.Pick? {
        val isAlbum = if (known?.title != null) known.isAlbum
        else !filed.isSong && !Normalize.isCollection(filed.album)
        if (!isAlbum) return null
        // Two people who keep a record under a style are as good as a tag, where it has none.
        val tags = known?.tags.orEmpty().ifEmpty { if (filed.lists >= AGREED) listOf(style) else emptyList() }
        if (!focus.admits(tags)) return null
        val name = focus.nameFor(tags) ?: return null
        val released = known?.released.orEmpty()
        if (!focus.years.admit(released)) return null
        return NewMusic.Pick(
            artist = filed.artist,
            album = known?.title ?: filed.album,
            released = released,
            art = filed.art,
            why = if (released.isEmpty()) name else "$name, ${released.take(4)}",
            heard = false,
            ownCover = filed.art != null
        )
    }

    private companion object {
        /** How many styles are looked through for one screen, and how many of them at a time. */
        const val PLACES = 8
        const val PLACES_AT_ONCE = 4

        /** How many records go in a helping, which is one question, and how many there are after the first two. */
        const val CHECKED = 40
        const val MORE = 3

        const val AGREED = 2
    }
}
