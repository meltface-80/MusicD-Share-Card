package com.musicd.sharecard.meta

import com.musicd.sharecard.library.Normalize

/** How Pitchfork writes the names of acts and albums, in its URLs and its lists. */
internal object PitchforkNames {

    private val APOSTROPHE = Regex("['‘’]")
    private val SPACES = Regex("\\s+")
    private val REVIEW_SLUG = Regex("/reviews/albums/([^/?#]+)")

    /**
     * A name as it stands in a review's URL. An apostrophe is dropped before the
     * folding, which would make a gap of it: "Don't" is "dont" there, not "don-t".
     */
    fun slugify(s: String): String =
        Normalize.text(s.replace(APOSTROPHE, "")).replace(SPACES, "-").trim('-')

    /**
     * What album a listed title may be naming: all of it, the part after a colon
     * (feeds often say "Artist: Album"), or it without its edition.
     */
    fun titleForms(listedTitle: String): Set<String> {
        val forms = linkedSetOf(Normalize.text(listedTitle))
        val colon = listedTitle.lastIndexOf(':')
        if (colon in 0 until listedTitle.length - 1) {
            forms += Normalize.text(listedTitle.substring(colon + 1))
        }
        forms += Normalize.text(Normalize.stripEdition(listedTitle))
        forms.remove("")
        return forms
    }

    /** The artist in a review's URL, which is "<artist>-<album>" with the album known. */
    fun artistFromReviewUrl(url: String, albumTitle: String): String? {
        val match = REVIEW_SLUG.find(url) ?: return null
        var slug = match.groupValues[1]
        val albumSlug = slugify(albumTitle)
        if (albumSlug.isNotEmpty() && slug.endsWith("-$albumSlug")) {
            slug = slug.dropLast(albumSlug.length + 1)
        }
        val words = slug.split("-").filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        return words.joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }
    }

    /** Whether two names are one act, give or take an article or a longer credit. */
    fun sameArtist(a: String, b: String): Boolean {
        val na = Normalize.text(a)
        val nb = Normalize.text(b)
        if (na == nb) return true
        val ka = Normalize.sortKey(na)
        val kb = Normalize.sortKey(nb)
        return ka.contains(kb) || kb.contains(ka)
    }
}
