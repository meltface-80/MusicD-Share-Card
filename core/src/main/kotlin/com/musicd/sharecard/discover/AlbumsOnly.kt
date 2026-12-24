package com.musicd.sharecard.discover

/**
 * The rule that keeps singles and EPs off the Discover screen.
 *
 * Only a release that says it is an album is kept. One with a type nobody here
 * has seen, or with no type at all, is left out: "cannot tell" is not "album".
 */
internal object AlbumsOnly {

    private const val ALBUM = "album"
    private const val NO_TYPE = "no type given"

    fun isAlbum(type: String?): Boolean = type != null && type.equals(ALBUM, ignoreCase = true)

    /** [isAlbum], counting what it turns away in [refused] under the wire's own word. */
    fun accepts(type: String?, refused: MutableMap<String, Int>?): Boolean {
        if (isAlbum(type)) return true
        refused?.merge(type ?: NO_TYPE, 1, Int::plus)
        return false
    }

    /** "701 Single, 220 EP": the reason a screen came out thin. */
    fun tally(refused: Map<String, Int>): String =
        refused.entries.joinToString(", ") { "${it.value} ${it.key}" }
}
