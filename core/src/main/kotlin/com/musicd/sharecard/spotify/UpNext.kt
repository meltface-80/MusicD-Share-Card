package com.musicd.sharecard.spotify

/**
 * The songs Spotify tells of, and what is known about them. Those in [open] can be changed: before
 * them are songs that were put into Spotify's own queue, which nobody but Spotify takes out, and
 * after them what it goes on with by itself.
 */
internal class UpNext(
    val told: List<Upcoming>,
    val open: IntRange,
    /** What follows them and was not told. */
    val rest: List<String> = emptyList(),
    /** Where each of [open] is in what plays, where that is known. */
    val places: List<Int> = emptyList(),
    /** What a change costs, or why there can be none. Empty where there is nothing to say. */
    val note: String = ""
) {

    /** Where the song at [index] is in what plays, or null when it is not known to be in there. */
    fun placeOf(index: Int): Int? = places.getOrNull(index - open.first).takeIf { index in open }

    companion object {
        const val SHUFFLED = "Shuffle is on, and Spotify tells only these songs. If you change them, shuffle " +
            "goes off and the music ends with the last one."
        const val ONLY_THESE = "Spotify tells only these songs. If you change them, the music ends with the last one."
        const val OTHERWISE = "Spotify plays these in an order of its own, so they cannot be changed here."

        /** How many songs in a row Spotify may leave out, because they cannot be played here. */
        private const val GAP = 10
        private val NONE = IntRange.EMPTY

        /** With nothing known of the list: all of them can be changed, and nothing comes after. */
        fun unknown(told: List<Upcoming>, note: String) = UpNext(told, told.indices, note = said(note, told))

        fun closed(told: List<Upcoming>, note: String = "") = UpNext(told, NONE, note = said(note, told))

        private fun said(note: String, told: List<Upcoming>) = if (told.isEmpty()) "" else note

        /**
         * [list] is all that plays, and [now] the song that is on. When it [repeats], it starts over
         * once it is through.
         */
        fun of(told: List<Upcoming>, list: List<Song>, now: Song, repeats: Boolean): UpNext {
            val places = list.indices.filter { list[it].uris.any(now.uris::contains) }
            val best = places.mapNotNull { at ->
                val after = (at + 1 until list.size) + if (repeats) 0 until at else NONE
                if (after.isEmpty()) closed(told) else fitted(told, list, after)
            }.minByOrNull { it.open.first }
            return best ?: closed(told, OTHERWISE)
        }

        /** From the first song on that Spotify tells out of the [list], in the order it [comes] in. */
        private fun fitted(told: List<Upcoming>, list: List<Song>, comes: List<Int>): UpNext? {
            for (from in told.indices) {
                val found = follow(told.drop(from), list, comes)
                if (found.isEmpty()) continue
                val left = comes.drop(found.last() + 1)
                if (from + found.size < told.size && left.size >= GAP) continue
                val rest = left.map(list::get).filter { it != SpotifyLists.NOTHING }.map { it.uri }
                return UpNext(told, from until from + found.size, rest, found.map(comes::get))
            }
            return null
        }

        /** Where in [comes] each of the songs is, up to the first that is not where it should be. */
        private fun follow(songs: List<Upcoming>, list: List<Song>, comes: List<Int>): List<Int> {
            val found = ArrayList<Int>()
            for (song in songs) {
                val from = if (found.isEmpty()) 0 else found.last() + 1
                val near = from until minOf(from + GAP, comes.size)
                found += near.firstOrNull { song.isOneOf(list[comes[it]]) } ?: break
            }
            return found
        }

        private fun Upcoming.isOneOf(song: Song) = uri in song.uris || linkedFrom in song.uris
    }
}
