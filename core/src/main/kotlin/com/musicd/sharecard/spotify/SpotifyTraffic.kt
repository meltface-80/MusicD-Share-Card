package com.musicd.sharecard.spotify

import com.musicd.sharecard.library.AttemptLog

/**
 * How often Spotify is asked, by everything in the app together, and how long it wants to be left alone.
 *
 * It publishes no number. It refuses, and says when it may be asked again: for every request when there
 * were too many at once, and for those of one kind when their quota is used up.
 */
internal class SpotifyTraffic(private val clock: () -> Long = System::currentTimeMillis) {

    /** When each kind of request may be sent again, and all of them under [ALL]. */
    private val until = mutableMapOf<String, Long>()
    private val sent = ArrayDeque<Long>()
    private val notes = AttemptLog(MAX_NOTES, "Spotify")

    /** The time from which [path] may be asked for, which may have passed. Zero when it was never refused. */
    @Synchronized
    fun openFrom(path: String): Long = maxOf(until[ALL] ?: 0, until[kindOf(path)] ?: 0)

    /** How long there is still to wait before [path] is asked for. */
    fun breakMs(path: String): Long = (openFrom(path) - clock()).coerceAtLeast(0)

    @Synchronized
    fun sent() {
        sent += clock()
        while (sent.first() < clock() - HOUR_MS) sent.removeFirst()
    }

    /** Spotify refused [path] because it was asked too much. [forS] is zero where it did not say for how long. */
    @Synchronized
    fun refused(path: String, forS: Long, isQuota: Boolean) {
        val waitS = if (forS > 0) forS else UNSAID_S
        val what = if (isQuota) kindOf(path) else ALL
        until[what] = maxOf(until[what] ?: 0, clock() + waitS * 1000)
        notes.note("asked too often: no more $what for $waitS s, after ${sent.size} requests within the hour")
    }

    @Synchronized
    fun report(): List<String> {
        val now = clock()
        val busiest = sent.groupingBy { (now - it) / MINUTE_MS }.eachCount().values.maxOrNull() ?: 0
        return listOf("requests within the hour: ${sent.count { it >= now - HOUR_MS }}, at most $busiest in a minute") +
            notes.all()
    }

    companion object {
        /** What a message says for [ms]: a minute at least, because nobody counts seconds. */
        fun inWords(ms: Long): String {
            val minutes = (ms + MINUTE_MS - 1) / MINUTE_MS
            val hours = (ms + HOUR_MS - 1) / HOUR_MS
            return when {
                minutes <= 1 -> "a minute"
                minutes <= MOST_MINUTES -> "$minutes minutes"
                else -> "$hours hours"
            }
        }

        /** Spotify does not tell which requests share a quota. Those about one thing are taken to. */
        private fun kindOf(path: String): String {
            val parts = path.substringBefore('?').split('/').filter(String::isNotEmpty)
            return parts.take(if (parts.firstOrNull() == "me") 2 else 1).joinToString("/")
        }

        private const val ALL = "requests"
        private const val MINUTE_MS = 60_000L
        private const val HOUR_MS = 60 * MINUTE_MS
        private const val MOST_MINUTES = 90

        /** As long as the time over which Spotify counts. */
        private const val UNSAID_S = 30L
        private const val MAX_NOTES = 4
    }
}
