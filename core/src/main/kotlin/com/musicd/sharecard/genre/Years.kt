package com.musicd.sharecard.genre

/**
 * The decades a record may be from, each named by its first year: 1980 to 2010 is the start of
 * the eighties to the end of the tens. An end that is null is open.
 */
data class Years(val from: Int? = null, val to: Int? = null) {

    val isAny: Boolean get() = from == null && to == null

    /** Whether a record [released] then may be shown. One nobody can date cannot be said to be from here. */
    fun admit(released: String?): Boolean {
        if (isAny) return true
        return isWithin(decadeOf(released) ?: return false)
    }

    /** The decades to look in, as of [year]. None when any will do. */
    fun decades(year: Int): List<Int> = if (isAny) emptyList() else upTo(year).filter(::isWithin)

    private fun isWithin(decade: Int) = decade >= (from ?: decade) && decade <= (to ?: decade)

    companion object {
        val ANY = Years()

        private const val FIRST = 1950
        private const val DECADE = 10
        private const val YEAR_DIGITS = 4

        /** The first year of the decade a record [released] then is from, or null for no known year. */
        fun decadeOf(released: String?): Int? =
            released?.take(YEAR_DIGITS)?.toIntOrNull()?.let { it - it.mod(DECADE) }

        /** The decades there are to choose from, as of [year]. */
        fun upTo(year: Int): List<Int> = (FIRST..year step DECADE).toList()

        /** From the page's two ends, in either order. What is not a decade is an open end. */
        fun parse(from: String?, to: String?): Years {
            val ends = listOf(from, to).map { end -> end?.toIntOrNull()?.takeIf { it >= FIRST && it % DECADE == 0 } }
            val (first, last) = if (null in ends) ends else ends.sortedBy { it }
            return Years(first, last)
        }
    }
}
