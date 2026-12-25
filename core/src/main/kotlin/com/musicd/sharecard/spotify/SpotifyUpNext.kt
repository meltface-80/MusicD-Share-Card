package com.musicd.sharecard.spotify

import com.musicd.sharecard.library.AttemptLog

/**
 * What comes after the song that is on, and changing it.
 *
 * Spotify lets no app take a song out of its queue, or move one. It does let an app start another
 * list at any second of a song, so a change is the same song from the same second, with the songs
 * as they are wanted behind it.
 */
internal class SpotifyUpNext(
    private val api: SpotifyApi,
    private val player: SpotifyPlayer,
    private val lists: SpotifyLists,
    private val remote: SpotifyRemote,
    private val waiting: Waiting,
    private val lineUp: SpotifyLineUp,
    private val clock: () -> Long = System::currentTimeMillis
) {

    private class MovedOn : SpotifyRefused(MOVED_ON)

    private class Seen(val now: NowOn?, val next: UpNext)

    private val notes = AttemptLog(MAX_NOTES, "Spotify")

    fun attempts(): List<String> = notes.all()

    fun look(): UpNext = see().next

    private fun see(): Seen {
        var now = playing()
        var told = player.queue()
        // Another song may have started between the two questions.
        if (now != null && told.after !in now.song.uris) {
            now = playing()
            told = player.queue()
        }
        return Seen(now, if (now == null) UpNext.closed(told.songs) else about(now, told.songs))
    }

    private fun about(now: NowOn, told: List<Upcoming>): UpNext {
        if (now.shuffled) return UpNext.unknown(told, UpNext.SHUFFLED)
        val lined = lineUp.last()
        val isOurs = now.from.isEmpty() && now.song.uris.any(lined.songs::contains)
        val list = if (isOurs) lined.songs.map { Song(setOf(it), 0, 0) } else lists.songs(now.from)
        return when {
            isOurs && lined.queued -> UpNext.closed(told, UpNext.OTHERWISE)
            list == null -> UpNext.unknown(told, UpNext.ONLY_THESE)
            else -> UpNext.of(told, list, now.song, now.repeats)
        }
    }

    /**
     * Has the songs come in this [order]: each is a place in [was], the songs as somebody saw them.
     * One that is not in it is taken out. What has been played since is let go of, and what
     * came into sight since stays where it is. Answers with how it is then.
     */
    @Synchronized
    fun change(was: List<String>, order: List<Int>): UpNext = try {
        changed(was, order)
    } catch (expected: MovedOn) {
        // Whoever asked has an old list before them.
        look().run { UpNext(told, open, rest, note = MOVED_ON) }
    }

    private fun changed(was: List<String>, order: List<Int>): UpNext {
        val seen = see()
        val next = seen.next
        val passed = passed(was, next)
        val wanted = order.map { it - passed }.filter { it >= 0 } + next.open.filter { it >= was.size - passed }
        if (wanted.any { it !in next.open } || wanted.distinct().size < wanted.size) throw MovedOn()
        if (wanted == next.open.toList()) return next
        if (seen.now?.playing != true) throw SpotifyRefused(PAUSED)
        // Shuffled, the new list would be too.
        if (seen.now.shuffled) api.put(SpotifyRemote.Dial.SHUFFLE.command("false"))
        val now = playing()?.takeIf { it.song == seen.now.song } ?: throw MovedOn()
        return start(now, next.told.take(next.open.first), wanted.map { next.told[it] }, next.rest)
    }

    /** Nobody would hear the last song start when it is the one that is on, so what waits for it goes along. */
    private fun start(now: NowOn, own: List<Upcoming>, songs: List<Upcoming>, rest: List<String>): UpNext {
        val next = songs.map { it.uri } + rest
        val waited = if (next.isEmpty()) waiting.all().flatMap { it.songs } else emptyList()
        notes.note("the queue was changed: " + lineUp.goOn(now, next + waited))
        if (waited.isNotEmpty()) waiting.clear()
        val note = if (waited.isEmpty()) "" else WAITED
        return UpNext(own + songs, own.size until own.size + songs.size, rest, note = note)
    }

    /** Goes to the song at [at] in [was], leaving out those before it. */
    @Synchronized
    fun goTo(was: List<String>, at: Int): SpotifyRemote.Outcome {
        val seen = see()
        val index = at - passed(was, seen.next)
        val song = seen.next.told.getOrNull(index) ?: throw MovedOn()
        val place = seen.next.placeOf(index)
        val from = seen.now?.from.orEmpty()
        return remote.goTo(song) {
            when {
                // One after the other, so that the rest stays in the order it is in.
                place == null || from.endsWith(SpotifyLists.LIKED) -> repeat(index + 1) { remote.next() }
                from.isEmpty() -> lineUp.play(lineUp.last().songs.drop(place))
                else -> remote.play(from, place)
            }
        }
    }

    /** How many of the songs somebody saw have been played since. */
    private fun passed(was: List<String>, next: UpNext): Int {
        val told = next.told.map { it.uri }
        return was.indices.firstOrNull { from ->
            val left = was.drop(from)
            val both = minOf(left.size, told.size)
            both > 0 && left.take(both) == told.take(both)
        } ?: throw MovedOn()
    }

    private fun playing(): NowOn? = NowOn.of(api.get(SpotifyPlayer.PLAYER), clock())

    private companion object {
        const val MAX_NOTES = 8
        const val MOVED_ON = "The music has moved on. This is how it is now."
        const val WAITED = "What was waiting for the last song comes next."
        const val PAUSED = "Spotify is paused. Press play first: a change starts the music again."
    }
}
