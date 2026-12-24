package com.musicd.sharecard.device

/**
 * What a file handed to Android is called. Android reads the kind of file off the
 * end of its name, so a long title must be cut without losing it.
 */
object CardFile {

    private const val MAX = 96

    /**
     * [raw] is the page's name for it, and [end] what the name must end in. The page
     * may choose the name but never the folder, so everything up to the last slash goes.
     */
    fun name(raw: String, end: String): String {
        val stem = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .removeSuffix(end)
            .take(MAX - end.length)
            .trim('.')
        return stem.ifEmpty { "card" } + end
    }
}
