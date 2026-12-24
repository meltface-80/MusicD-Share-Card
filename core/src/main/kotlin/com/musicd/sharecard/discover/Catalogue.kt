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
     */
    fun picks(focus: Focus, turn: Int, year: Int, skip: (Filed) -> Boolean, last: (Filed) -> Boolean): Shelf {
        val places = places(focus.styles(turn), focus.years.decades(year), turn).take(PLACES)
        if (places.isEmpty()) return Shelf(emptyList())
        val kept = atOnce(places.map { (style, decade) -> { playlists.of(style, decade) } })
            .map { it.getOrDefault(emptyList()) }
        val filed = interleave(
            places.zip(kept) { (style, _), records ->
                // An act's best known record may be from another decade than the one asked for.
                records.filterNot(skip).sortedBy(last)
                    .distinctBy { if (focus.years.isAny) Normalize.act(it.artist) else it }.map { style to it }
            }
        ).distinctBy { (_, it) -> recordKey(it.artist, it.album) }
        return checked(focus, filed)
    }

    /** Those of [filed] that are what was asked for. A few are looked up at a time, until there are enough. */
    private fun checked(focus: Focus, filed: List<Pair<String, Filed>>): Shelf {
        var shelf = Shelf(emptyList())
        for (some in filed.chunked(CHECKED).take(ROUNDS)) {
            val known = genres.of(some.map { (_, it) -> it.artist to it.album })
            val picks = some.mapNotNull { (style, it) -> pick(focus, style, it, known[recordKey(it.artist, it.album)]) }
            shelf = Shelf(shelf.picks + picks, whole = some.all { (_, it) -> recordKey(it.artist, it.album) in known })
            if (!shelf.whole || shelf.picks.distinctBy { Normalize.act(it.artist) }.size >= NewMusic.WANTED) break
        }
        return shelf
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
        /** How many styles are looked through for one screen. Each is half a dozen requests. */
        const val PLACES = 8

        /** How many records are checked at a time, which is three questions to MusicBrainz, and how often. */
        const val CHECKED = 60
        const val ROUNDS = 3
        const val AGREED = 2
    }
}
