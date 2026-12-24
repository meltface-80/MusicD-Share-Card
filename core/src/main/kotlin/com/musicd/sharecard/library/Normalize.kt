package com.musicd.sharecard.library

import java.text.Normalizer

/**
 * How this app compares names: of acts, of albums, and of either inside a sentence.
 *
 * Everything that matches a name goes through here, so that one lookup cannot accept
 * what another refuses, or cache under one spelling and read back under another.
 */
object Normalize {

    private val COMBINING = Regex("[\\u0300-\\u036f]")
    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val NO_LETTER = Regex("[^\\p{Ll}\\p{Lo}\\p{Nd}]+")
    private val LEADING_ARTICLE = Regex("^(the|a|an) ")

    /**
     * Letters that Unicode does not split into a plain letter and an accent. Without
     * this they would be dropped, and "Ænima" would be "nima".
     */
    private val LIGATURES = mapOf(
        'æ' to "ae", 'œ' to "oe", 'ø' to "o", 'ß' to "ss",
        'đ' to "d", 'ð' to "d", 'þ' to "th", 'ł' to "l", 'ħ' to "h", 'ı' to "i"
    )

    /**
     * A hash before a digit is the word "number". Wikipedia cannot have a hash in a
     * title, so "#1 Record" is filed as "Number 1 Record". Only before a digit, because
     * a hash is also a sharp: "Prelude in C# Minor".
     */
    private val HASH_NUMBER = Regex("#(\\d)")

    /**
     * Lower case, no accents, and everything but letters and digits as single spaces.
     *
     * A name with nothing of the Latin alphabet in it keeps its own letters. Folded to
     * nothing, every record in Greek or Japanese would be the same one.
     */
    fun text(s: String?): String {
        if (s.isNullOrEmpty()) return ""
        val expanded = buildString {
            for (c in s.lowercase()) append(LIGATURES[c] ?: c)
        }
        val spelled = HASH_NUMBER.replace(expanded) { "number " + it.groupValues[1] }
        val folded = Normalizer.normalize(spelled, Normalizer.Form.NFKD)
        val plain = COMBINING.replace(folded, "")
        return plain.replace(NON_ALNUM, " ").trim()
            .ifEmpty { plain.replace(NO_LETTER, " ").trim() }
    }

    /** Without a leading article. For matching only; what is shown keeps it. */
    fun sortKey(normalized: String): String = LEADING_ARTICLE.replace(normalized, "")

    /** An act as one key, for telling two of them apart: a sleeve leaves "The" out as often as not. */
    fun act(name: String): String = sortKey(text(name))

    /** Whether an album's name is that of a concert or a collection, and not of one new work. */
    fun isCollection(title: String): Boolean = COLLECTION.containsMatchIn(text(title))

    private val COLLECTION =
        Regex("""\b(?:live|best of|greatest|essential|anthology|collection|complete|hits|box ?set)\b""")

    /**
     * Whether two names are the same act or the same record, where one may say more
     * after the name: "Jay Z feat. Alicia Keys", "Spiderland (Slint album)".
     *
     * They have to agree from the first word, because matching anywhere would find "The
     * Who" in "The Guess Who". So "Eno" is not "Brian Eno" here: no match is better than
     * a wrong one. It cannot tell "Eagles" from "Eagles of Death Metal".
     */
    fun namesOverlap(a: String, b: String): Boolean {
        val na = sortKey(text(a))
        val nb = sortKey(text(b))
        if (na.isEmpty() || nb.isEmpty()) return false
        if (na == nb) return true
        // Wikipedia's titles are often "Title (album)" or "Artist (band)".
        val strippedA = DESCRIPTOR.replace(na, "").trim()
        val strippedB = DESCRIPTOR.replace(nb, "").trim()
        if (strippedA == strippedB) return true
        return startsWithWords(strippedA, strippedB) || startsWithWords(strippedB, strippedA)
    }

    /**
     * The word that two names which [namesOverlap] both begin with. A name can be looked for among
     * thousands by it, where comparing it with each would take seconds.
     */
    fun firstWord(name: String): String {
        val key = act(name)
        return DESCRIPTOR.replace(key, "").trim().ifEmpty { key }.substringBefore(' ')
    }

    /**
     * Whether a text names an act: all the words of [needle], in a row, anywhere in
     * [haystack]. Whole words, so that "Low" is not found in "Lowlife".
     *
     * "And" is left out of both, because one side may write it as "&". "The" is not, or
     * "The Who" would be found in "The Guess Who".
     */
    fun mentions(haystack: String, needle: String): Boolean {
        val hay = words(haystack)
        val name = words(needle)
        if (hay.isEmpty() || name.isEmpty() || name.size > hay.size) return false
        return (0..hay.size - name.size).any { at ->
            name.indices.all { hay[at + it] == name[it] }
        }
    }

    private fun words(s: String): List<String> =
        text(s).split(" ").filter { it.isNotEmpty() && it != "and" }

    /** Word by word and not by characters, or "the beat" would begin "the beatles". */
    private fun startsWithWords(hay: String, needle: String): Boolean {
        val h = hay.split(" ").filter(String::isNotEmpty)
        val n = needle.split(" ").filter(String::isNotEmpty)
        if (n.isEmpty() || n.size > h.size) return false
        return n.indices.all { h[it] == n[it] }
    }

    private val DESCRIPTOR = Regex("\\b(album|band|musician|singer|song)\\b")

    /**
     * A title without the edition a service adds to it: "Album (Deluxe Edition)" is the
     * record everyone else files under "Album".
     *
     * Only a bracket at the end, and only with one of the [EDITIONS] in it. Other
     * brackets belong to the name, as in "(What's the Story) Morning Glory?", and taking
     * too much off finds a different record.
     */
    fun stripEdition(title: String): String {
        var out = title.trim()
        while (true) {
            val m = TRAILING_BRACKET.find(out) ?: break
            val inside = m.groupValues[1].ifEmpty { m.groupValues[2] }
            if (!EDITIONS.containsMatchIn(text(inside))) break
            val next = out.removeRange(m.range).trim().trimEnd('-', '\u2013').trim()
            if (next.isEmpty()) break
            out = next
        }
        return out
    }

    /** An album as the record itself is called: no edition, and nothing about the sound. */
    fun albumName(title: String): String = SoundQuality.strip(stripEdition(SoundQuality.strip(title)))

    // Every literal bracket is escaped: Android's regex engine refuses a bare one.
    private val TRAILING_BRACKET = Regex("\\s*(?:\\(([^()]*)\\)|\\[([^\\[\\]]*)\\])\\s*$")

    /**
     * Whole words, looked for in what [text] makes of a bracket. Not "version" by itself:
     * "(Taylor's Version)" is another record, not another edition. Nor "live" or "remix",
     * unless the remix is dated, which is how an old record mixed again is sold.
     */
    private val EDITIONS = Regex(
        """\b(?:deluxe|expanded|limited|bonus|collectors?|anniversary|mono|stereo|explicit""" +
            """|editions?|edicion|edicao|edizione|special version|clean version|box ?set""" +
            """|re ?master\w*|re ?issued?|re ?releas\w*|re ?press(?:ed|ing)?""" +
            """|(?:19|20)\d\d (?:digital )?(?:re ?)?(?:mix|master))\b|^clean$"""
    )

    /**
     * The first act in a credit, for a search: "Stan Getz / Cal Tjader / Alan Jay Lerner"
     * is no act anybody has a page for. The card itself still shows the whole credit.
     *
     * A slash separates only with a space beside it, so "AC/DC" stays whole. So does
     * anything with a comma, an "&" or "with" in it, which are part of too many names:
     * "Earth, Wind & Fire", "Sleeping with Sirens".
     */
    fun primaryArtist(artist: String?): String {
        val whole = artist?.trim().orEmpty()
        if (whole.isEmpty()) return ""
        val first = CREDIT_SEPARATOR.split(whole).firstOrNull()?.trim().orEmpty()
        // A credit that begins with a separator would leave nothing.
        return first.ifEmpty { whole }
    }

    private val CREDIT_SEPARATOR = Regex(
        """\s+/\s*|\s*/\s+|\s*;\s*|\s+(?:feat\.?|ft\.?|featuring)\s+""",
        RegexOption.IGNORE_CASE
    )
}
