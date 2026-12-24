package com.musicd.sharecard.meta

import com.musicd.sharecard.meta.StreamingLinks.searchQuery

/**
 * Where the words about a record, or about the act that made it, come from.
 *
 * The album sources are on unless somebody switches them off, unlike services and
 * rooms: they are the blurb and the score the card is built around. The artist ones are
 * off until they are asked for.
 *
 * AllMusic is a search link, because its album addresses end in an id that cannot be
 * made from a name. The shapes of its links are documented and not tried on the site.
 */
object Reviews {

    enum class Kind { ALBUM, ARTIST }

    data class Source(
        val id: String,
        val name: String,
        val kind: Kind,
        val onByDefault: Boolean,
        /**
         * The label on the chip. Always a constant and never made from a record: a chip
         * is a quarter of a phone wide, and a credit can be four names long.
         */
        val chip: String = if (kind == Kind.ARTIST) "$name artist" else name
    )

    const val WIKIPEDIA = "wikipedia"
    const val PITCHFORK = "pitchfork"
    const val ALLMUSIC = "allmusic"
    const val WIKIPEDIA_ARTIST = "wikipedia-artist"
    const val ALLMUSIC_ARTIST = "allmusic-artist"

    val ALL = listOf(
        Source(WIKIPEDIA, "Wikipedia", Kind.ALBUM, true),
        Source(PITCHFORK, "Pitchfork", Kind.ALBUM, true),
        Source(ALLMUSIC, "AllMusic", Kind.ALBUM, true),
        Source(WIKIPEDIA_ARTIST, "Wikipedia", Kind.ARTIST, false),
        Source(ALLMUSIC_ARTIST, "AllMusic", Kind.ARTIST, false)
    )

    /** The chip label for a source, by id. */
    fun chip(id: String): String? = ALL.firstOrNull { it.id == id }?.chip

    fun onByDefault(id: String): Boolean = ALL.firstOrNull { it.id == id }?.onByDefault ?: false

    /** The ids this app knows, for a stored set to be checked against. */
    val IDS: Set<String> = ALL.mapTo(LinkedHashSet()) { it.id }

    /** AllMusic's album search, or null when there is nothing worth searching for. */
    fun albumUrl(artist: String?, album: String): String? =
        searchQuery(artist, album)?.let { "https://www.allmusic.com/search/albums/$it" }

    /**
     * AllMusic's artist search. The name is passed as the artist and not as the album,
     * because that is the one [searchQuery] shortens to the first credited act.
     */
    fun artistUrl(artist: String?): String? =
        artist?.takeIf { it.isNotBlank() }
            ?.let { searchQuery(it, "") }
            ?.let { "https://www.allmusic.com/search/artists/$it" }
}
