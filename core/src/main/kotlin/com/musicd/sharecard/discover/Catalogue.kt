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
     */
    fun picks(focus: Focus, turn: Int, skip: (Filed) -> Boolean, last: (Filed) -> Boolean): Shelf {
        val styles = focus.styles(turn).take(STYLES)
        if (styles.isEmpty()) return Shelf(emptyList())
        val each = maxOf(CHECKED / styles.size, 1)
        val kept = atOnce(styles.map { style -> { playlists.of(style) } }).map { it.getOrDefault(emptyList()) }
        val filed = interleave(
            styles.zip(kept) { style, records ->
                records.filterNot(skip).sortedBy(last)
                    .distinctBy { Normalize.act(it.artist) }.take(each).map { style to it }
            }
        ).distinctBy { (_, it) -> recordKey(it.artist, it.album) }
        val known = genres.of(filed.map { (_, it) -> it.artist to it.album })
        val picks = filed.mapNotNull { (style, it) -> pick(focus, style, it, known[recordKey(it.artist, it.album)]) }
        return Shelf(picks, whole = filed.all { (_, it) -> recordKey(it.artist, it.album) in known })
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
        const val STYLES = 8

        /** How many records are checked: three questions to MusicBrainz. */
        const val CHECKED = 60
        const val AGREED = 2
    }
}
