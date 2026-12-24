package com.musicd.sharecard.device

/**
 * What a copied card is called.
 *
 * In here rather than in the Android shell because it is the part that can be
 * wrong on its own. ANDROID READS WHAT KIND OF FILE THIS IS OFF THE END OF ITS
 * NAME, and that is all the app being pasted into has to go on: a name cut to
 * length from the front loses its ".png" on a long title, and the picture
 * arrives as a file of no known kind.
 */
object CardFile {

    private const val END = ".png"
    private const val MAX = 96

    /**
     * [raw] is the page's name for the card. The page may choose the name and
     * never the folder, so everything up to the last slash of either kind goes.
     */
    fun name(raw: String): String {
        val stem = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .removeSuffix(END)
            .take(MAX - END.length)
            .trim('.')
        return stem.ifEmpty { "card" } + END
    }
}
