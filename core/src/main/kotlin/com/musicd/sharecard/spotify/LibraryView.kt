package com.musicd.sharecard.spotify

import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.library.Normalize
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/** How somebody wants their library: narrowed to what, and in which order. */
internal data class LibraryView(
    val focus: Focus = Focus.NONE,
    /** Saved in the last so many days, or 0 for whenever it was. */
    val savedWithin: Int = 0,
    val sort: Sort = Sort.ADDED,
    /** From the end of the order: Z to A, or the newest first. */
    val isDown: Boolean = true,
    /** Fixes one shuffle, so that it is the same when it is asked for again. */
    val seed: Int = 0,
    /** What was typed: each of its words is somewhere in the name or the act. */
    val find: String = ""
) {
    /** The page names an order by [wire]. */
    enum class Sort(val wire: String) {
        ADDED("added"), NAME("name"), BY("by"), RELEASED("released"), SONGS("songs"), RANDOM("random");

        companion object {
            fun of(wire: String?): Sort = entries.firstOrNull { it.wire == wire } ?: ADDED
        }
    }

    /** Whether it depends on what Spotify does not know: what kind of music a record is, and its first day. */
    val needsFiling: Boolean get() = !focus.isEmpty || sort == Sort.RELEASED

    /**
     * What belongs in this view, in its order. While some are still [beingFiled], one that nothing is
     * known of is left out of a focus: it may turn out to be what was asked to be left out.
     */
    fun arrange(all: List<Filed>, beingFiled: Boolean, now: Instant = Instant.now()): List<Filed> {
        val since = now.minus(savedWithin.toLong(), ChronoUnit.DAYS).toString()
        // "R.E.M." is one word of three, which stay together.
        val typed = find.split(' ').map(Normalize::text).filter { it.isNotEmpty() }
        return ordered(
            all.filter { savedWithin == 0 || it.kept.addedAt >= since }
                .filter { one -> typed.all { it in one.words } }
                .filter { focus.isEmpty || !(beingFiled && it.known == null) }
                .filter { focus.isEmpty || focus.admitsPlaces(it.places) && focus.years.admit(it.released) }
        )
    }

    private fun ordered(some: List<Filed>): List<Filed> = when (sort) {
        // It comes newest first.
        Sort.ADDED -> if (isDown) some else some.reversed()
        Sort.RANDOM -> some.sortedBy { it.kept.uri }.shuffled(Random(seed))
        Sort.NAME -> some.sortedWith(way(NAME).then(BY))
        // An act's records in the order they came out, whichever way the acts go.
        Sort.BY -> some.sortedWith(way(BY).then(RELEASED).then(NAME))
        Sort.RELEASED -> some.sortedWith(compareBy<Filed> { it.released.isEmpty() }.then(way(RELEASED)).then(NAME))
        Sort.SONGS -> some.sortedWith(way(compareBy<Filed> { it.kept.songs }).then(NAME))
    }

    private fun way(order: Comparator<Filed>): Comparator<Filed> = if (isDown) order.reversed() else order

    private companion object {
        val NAME = compareBy<Filed> { it.nameKey }
        val BY = compareBy<Filed> { it.byKey }
        val RELEASED = compareBy<Filed> { it.released }
    }
}
