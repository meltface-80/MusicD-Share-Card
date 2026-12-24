package com.musicd.sharecard.library

/**
 * The sound quality an app writes into a name. Spotify gives its act as "Iron Maiden •
 * Lossless", and that is no act anybody can look up.
 *
 * It goes only from the end, set apart by a bullet or in brackets, and only when every
 * word of it is about sound: "(Live)" and "(2015 Remaster)" are the name of the record.
 */
object SoundQuality {

    /** [name] without it. A name that is nothing else is left as it is. */
    fun strip(name: String): String {
        var out = name.trim()
        while (true) {
            val label = LABEL.find(out) ?: return out
            val rest = out.substring(0, label.range.first).trim()
            if (rest.isEmpty()) return out
            out = rest
        }
    }

    private const val WORD =
        """(?:(?:ultra[ -]?)?hi[ -]?res(?:olution)?|(?:ultra )?hd|hi-?fi|lossless|audio""" +
            """|flac|alac|mqa|aac|mp3|dsd\d*|dolby atmos""" +
            """|(?:16|24|32)[ -]?bits?|\d{2,3}(?:[.,]\d{1,2})? ?khz|\d{2,4} ?kb(?:ps|it/s)""" +
            """|(?:16|24|32)/(?:44|48|88|96|176|192|352|384)(?:[.,]\d)?)"""

    private const val WORDS = """$WORD(?:[ ,/•·-]+$WORD)*"""

    private val LABEL = Regex(
        """(?:\s*[•·|]\s*$WORDS|\s*\($WORDS\)|\s*\[$WORDS\])\s*$""", RegexOption.IGNORE_CASE
    )
}
