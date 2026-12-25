package com.musicd.sharecard.spotify

/**
 * Looking at what Spotify plays without anybody having pressed anything: when somebody comes back to
 * the app, and when the song is over. It says when the next look is worth it, and keeps them so few
 * that nothing somebody presses is ever refused because of them.
 */
internal class OwnLooks(
    private val traffic: SpotifyTraffic,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val looks = ArrayDeque<Long>()

    /** How many looks in a row found a song at its end, or nothing at all. */
    private var late = 0

    /** Zero when Spotify may be asked now, which then counts as a look, or how long to wait. */
    @Synchronized
    fun begin(): Long {
        val now = clock()
        while (looks.isNotEmpty() && looks.first() <= now - HOUR_MS) looks.removeFirst()
        val refusedTill = traffic.openFrom(SpotifyPlayer.PLAYER)
        val quietTill = if (refusedTill == 0L) 0 else refusedTill + AFTER_A_REFUSAL_MS
        val roomFrom = if (looks.size < MOST_AN_HOUR) 0 else looks.first() + HOUR_MS
        val wait = maxOf(quietTill, roomFrom) - now
        if (wait > 0) return wait
        looks += now
        return 0
    }

    /**
     * How long until what is [on] has changed by itself: when its song is over, and a moment for Spotify
     * to know. Null when nothing plays. Spotify that still has the old song is asked less and less often.
     */
    @Synchronized
    fun nextMs(on: OnDevice?): Long? {
        if (on?.playing != true || on.lengthMs <= 0) {
            late = 0
            return null
        }
        val left = (on.lengthMs - on.atMs).coerceAtLeast(0)
        late = if (left < MOMENT_MS) late + 1 else 0
        return pause()?.let { left + it }
    }

    /** The same after a look that was not answered. */
    @Synchronized
    fun nextAfterNothing(): Long? {
        late++
        return pause()
    }

    private fun pause(): Long? = if (late > MOST_LATE) null else MOMENT_MS shl late

    @Synchronized
    fun report(): String = "looks by itself within the hour: ${looks.count { it > clock() - HOUR_MS }}"

    companion object {
        const val MOST_AN_HOUR = 60

        /** What somebody presses comes first for a while. */
        const val AFTER_A_REFUSAL_MS = 15 * 60_000L

        const val MOMENT_MS = 2_000L

        /** Two minutes in all. By then the music has stopped in a way that Spotify does not tell. */
        private const val MOST_LATE = 5
        private const val HOUR_MS = 60 * 60_000L
    }
}
