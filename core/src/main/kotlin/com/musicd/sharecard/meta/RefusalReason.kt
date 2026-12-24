package com.musicd.sharecard.meta

/**
 * The body of a refused request as one short line, for the diagnostics. A status says
 * that something was refused; the body says what.
 *
 * Written without regexes: Android's engine refuses some that this JVM accepts, and in
 * a static initialiser that takes the whole app down.
 */
internal object RefusalReason {

    /** " (the reason)", at most [max] characters of it, or nothing for an empty body. */
    fun of(body: String?, max: Int): String {
        val text = unmarkup(oneLine(body.orEmpty()))
        if (text.isEmpty()) return ""
        val cut = if (text.length > max) text.take(max).trimEnd() + "\u2026" else text
        return " ($cut)"
    }

    /**
     * [text] without its tags, when it is a web page: an error page is mostly markup,
     * which would use up the space the sentence needs.
     *
     * Anything that is not a page is left alone, because a message may hold an angle
     * bracket of its own ("expected <artist>"). A "<" that never closes is kept too,
     * rather than taking the rest of the text with it.
     */
    fun unmarkup(text: String): String {
        val lower = text.lowercase()
        val isPage = text.startsWith("<") || lower.contains("<html") || lower.contains("<!doctype")
        if (!isPage) return text

        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val close = if (text[i] == '<') text.indexOf('>', i) else -1
            if (close >= 0) {
                out.append(' ')
                i = close + 1
            } else {
                out.append(text[i])
                i++
            }
        }
        return oneLine(out.toString())
    }

    /** Every run of whitespace as one space, with none at either end. */
    private fun oneLine(text: String): String {
        val out = StringBuilder()
        var pending = false
        for (c in text) {
            if (c.isWhitespace()) {
                pending = out.isNotEmpty()
            } else {
                if (pending) out.append(' ')
                pending = false
                out.append(c)
            }
        }
        return out.toString()
    }
}
