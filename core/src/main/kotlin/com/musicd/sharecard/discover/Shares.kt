package com.musicd.sharecard.discover

import com.musicd.sharecard.library.Normalize

/**
 * Who comes next on a screen with room for [limit] records, while some of the [places] that
 * fill it are still looking.
 *
 * They take turns, and a place has no more than its share until it is known that others have
 * less, so a quick one cannot take the room of a slow one. An act is there once. What was
 * [seen] before comes only when there is nothing else.
 */
internal class Shares(private val limit: Int, places: Int, private val seen: Set<String>) {

    private class Place {
        val waiting = ArrayDeque<NewMusic.Pick>()
        var taken = 0
        var isDone = false
    }

    private val places = List(places) { Place() }
    private val again = ArrayList<List<NewMusic.Pick>>()
    private val acts = HashSet<String>()

    val isFull: Boolean get() = acts.size >= limit

    /** Adds what [place] has found. It may find more later, but nobody waits for that. */
    fun add(place: Int, picks: List<NewMusic.Pick>) {
        val (old, new) = picks.partition { it.key in seen }
        places[place].waiting += new
        places[place].isDone = true
        again += old
    }

    /** Lets what was seen before have the room that is left. */
    fun addSeen() {
        again.forEach { places.first().waiting += it }
        again.clear()
    }

    /** Those who have their place on the screen now, after the ones that were there. */
    fun next(): List<NewMusic.Pick> {
        val out = ArrayList<NewMusic.Pick>()
        while (!isFull) {
            for (place in places) place.waiting.removeAll { Normalize.act(it.artist) in acts }
            val share = share()
            val place = places.filter { it.waiting.isNotEmpty() && it.taken < share }.minByOrNull { it.taken } ?: break
            val pick = place.waiting.removeFirst()
            place.taken++
            acts += Normalize.act(pick.artist)
            out += pick
        }
        return out
    }

    /** What is left for each place, once those who have less than that have been given all of theirs. */
    private fun share(): Int {
        var room = limit
        var open = places.size
        for (has in places.filter { it.isDone }.map { it.taken + it.waiting.size }.sorted()) {
            if (has * open > room) break
            room -= has
            open--
        }
        return if (open == 0) limit else (room + open - 1) / open
    }
}
