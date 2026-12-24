package com.musicd.sharecard.roon

import com.musicd.sharecard.library.Normalize

/**
 * What to put in Roon's search box for a record.
 *
 * A suggestion is spelled the way a shop spells it ("Ignition (2008 Remaster)") and a
 * library the way its owner has it ("Ignition"), so the box gets the plain name of the
 * album and the first credited act.
 */
internal object RoonSearch {

    fun input(album: String, artist: String): String =
        (Normalize.primaryArtist(artist) + " " + Normalize.stripEdition(album)).trim()

    /**
     * Every form worth trying, most specific first and none of them twice, so that an
     * ordinary record costs one search. The album on its own is there because an
     * artist is more words to fail on, and the rows are checked for the artist anyway.
     * The names as they were given come last, for a library that uses them.
     */
    fun queries(album: String, artist: String): List<String> {
        val act = Normalize.primaryArtist(artist)
        return listOf(input(album, artist), Normalize.stripEdition(album), "$act $album", album)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }
}
