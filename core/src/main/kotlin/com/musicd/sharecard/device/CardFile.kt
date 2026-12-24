package com.musicd.sharecard.device

/**
 * What a copied card is called. Android reads the kind of file off the end of its
 * name, so a long title must be cut without losing the ".png".
 */
object CardFile {

    private const val END = ".png"
    private const val MAX = 96

    /**
     * [raw] is the page's name for the card. The page may choose the name but
     * never the folder, so everything up to the last slash goes.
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
