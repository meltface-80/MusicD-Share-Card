package com.musicd.sharecard.meta

import com.musicd.sharecard.library.Normalize

/** Reads the score off one Pitchfork review page. */
internal object PitchforkPage {

    /**
     * What a page turned out to be. The two failures are kept apart because they
     * are fixed in different places, and the diagnostics name which one it was.
     */
    sealed class Outcome {
        data class Found(val review: Pitchfork.Review) : Outcome()
        object NoScore : Outcome()
        data class WrongArtist(val onPage: String) : Outcome()
    }

    /**
     * The review on the page at [url]. The artist in the URL has to be the one asked
     * about, because two acts can have an album of the same name.
     */
    fun read(html: String, url: String, title: String, artist: String): Outcome {
        val rating = rating(html) ?: return Outcome.NoScore
        val onPage = PitchforkNames.artistFromReviewUrl(url, title) ?: return Outcome.WrongArtist("")
        val found = Normalize.text(onPage)
        val wanted = Normalize.text(artist)
        if (!found.equals(wanted, ignoreCase = true) &&
            !Normalize.sortKey(found).contains(Normalize.sortKey(wanted))
        ) {
            return Outcome.WrongArtist(onPage)
        }
        return Outcome.Found(
            Pitchfork.Review(url = url, score = rating.first, isBestNewMusic = rating.second)
        )
    }

    /**
     * The score and the Best New Music flag, from either shape a page may use.
     *
     * The flag is taken from beside the score. The words "Best New Music" are in the
     * navigation of every Pitchfork page, so looking for them is the last resort, for
     * the older pages that have a bare number and no flag.
     */
    fun rating(html: String): Pair<Double, Boolean>? {
        for (match in RATING_OBJECT.findAll(html)) {
            val body = match.groupValues[1]
            val score = scoreIn(SCORE, body) ?: continue
            return score to BNM_FLAG.containsMatchIn(body)
        }
        return scoreIn(RATING_SCALAR, html)?.let { it to BNM_WORDS.containsMatchIn(html) }
    }

    private fun scoreIn(pattern: Regex, text: String): Double? =
        pattern.find(text)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it in 0.0..10.0 }

    // The closing braces are escaped because Android's regex engine refuses a bare one.

    /** `"ratingValue": { "score": "8.5", "isBestNewMusic": true }`, bounded in length. */
    private val RATING_OBJECT = Regex("\"ratingValue\"\\s*:\\s*\\{([^{}]{0,600})\\}")
    private val SCORE = Regex("\"score\"\\s*:\\s*\"?([0-9]{1,2}(?:\\.[0-9])?)\"?")
    private val BNM_FLAG = Regex("\"isBestNew(?:Music|Reissue)\"\\s*:\\s*true")

    /** `"ratingValue": 8.5`, the older shape. */
    private val RATING_SCALAR = Regex("\"ratingValue\"\\s*:\\s*\"?([0-9]{1,2}(?:\\.[0-9])?)\"?")
    private val BNM_WORDS = Regex("best[ -]?new[ -]?music", RegexOption.IGNORE_CASE)
}
