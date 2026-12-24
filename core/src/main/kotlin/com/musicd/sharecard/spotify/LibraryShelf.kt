package com.musicd.sharecard.spotify

import com.musicd.sharecard.Changes
import com.musicd.sharecard.Log
import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.library.atOnce
import com.musicd.sharecard.spotify.SpotifyLibrary.Part

/**
 * All of one shelf. Spotify gives fifty at a time and a library may have many thousands, so it is
 * read once behind the screens, shown as it comes and written down in [file]. From then on only what
 * changed is asked for: what is new is on top, and what is gone moves everything after it up.
 */
internal class LibraryShelf(
    private val name: String,
    private val file: TabFile,
    /** Whether the last saved comes first. In any other order nothing can be told from a part, so all is read again. */
    private val isNewestFirst: Boolean,
    private val changes: Changes,
    private val notes: AttemptLog,
    private val filed: (Kept) -> Filed,
    private val behind: (() -> Unit) -> Unit,
    private val pause: (Long) -> Unit = Thread::sleep,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ask: (from: Int, many: Int) -> Part
) {
    /** What there is to show, out of [total]. [trouble] is why the last reading ended early. */
    class Now(val items: List<Filed>, val total: Int, val isReading: Boolean, val trouble: String? = null) {
        val isWhole: Boolean get() = items.size >= total
    }

    @Volatile var now = Now(emptyList(), 0, isReading = false)
        private set

    private var readAt: Long? = null

    /** When Spotify would not go on. It is not asked again at every touch of the screen. */
    private var gaveUpAt: Long? = null

    /** Which reading was begun last, or forgotten since, and which was the last one to be finished. */
    @Volatile var turn = 0
        private set
    @Volatile var whole = 0
        private set

    /** Has it read, or looked through for changes, if that was not done within the hour or [again] is asked for. */
    fun open(again: Boolean) {
        begin(again)?.let { behind(it::run) }
    }

    @Synchronized
    private fun begin(again: Boolean): Reading? {
        if (now.isReading || !again && (isWithin(KEPT_MS, readAt) || isWithin(REST_MS, gaveUpAt))) return null
        now = Now(now.items, now.total, isReading = true)
        changes.tell()
        return Reading(++turn)
    }

    private fun isWithin(ms: Long, at: Long?) = at != null && clock() - at <= ms

    /** What is there may have changed, and is looked through when somebody opens it the next time. */
    @Synchronized
    fun doubt() {
        readAt = null
    }

    @Synchronized
    fun forget() {
        turn++
        readAt = null
        gaveUpAt = null
        now = Now(emptyList(), 0, isReading = false)
        file.delete()
    }

    /** One look through the shelf at Spotify, on a thread of its own. It is over when another one has begun. */
    private inner class Reading(private val mine: Int) {

        fun run() {
            var trouble: String? = null
            try {
                val began = clock()
                val kept = if (isNewestFirst) now.items.ifEmpty(::recall) else emptyList()
                val top = patiently { ask(0, PAGE) }
                goOn(if (kept.isEmpty()) startOver(top) else settled(kept, top), top.total)
                notes.note("$name: ${now.items.size} of ${top.total} in ${clock() - began} ms")
            } catch (e: SpotifyRefused) {
                trouble = e.why
            } catch (t: Throwable) {
                Log.w("Library", "could not read the $name: $t")
                trouble = SpotifySignIn.NO_ANSWER
            }
            trouble?.let { notes.note("$name: stopped at ${now.items.size}: $it") }
            finish(trouble)
            // The first search would wait for this.
            now.items.forEach { it.words }
        }

        private fun recall(): List<Filed> =
            file.read().map { filed(kept(it)) }.also { if (it.isNotEmpty()) show(it, it.size) }

        private fun startOver(top: Part): List<Filed> = top.items.map(filed).also(::write)

        /** What was kept, brought in line with what Spotify has now. */
        private fun settled(kept: List<Filed>, top: Part): List<Filed> {
            val places = HashMap<String, Int>()
            kept.forEachIndexed { at, one -> places.putIfAbsent(one.kept.uri, at) }
            val last = top.items.indexOfLast { it.uri in places }
            if (last < 0) return startOver(top)
            val all = ArrayList(
                top.items.take(last + 1).map(filed) + kept.drop(places.getValue(top.items[last].uri) + 1)
            )
            repeat(MOST_GONE) {
                if (isAt(all, all.lastIndex)) {
                    if (all.map { it.kept } != kept.map { it.kept }) write(all)
                    return all
                }
                all.removeAt(firstGone(all))
            }
            return startOver(top)
        }

        private fun isAt(all: List<Filed>, at: Int): Boolean =
            patiently { ask(at, 1) }.items.firstOrNull()?.uri == all[at].kept.uri

        /** Everything before it is in its place, and nothing after it is: a dozen questions find one in thousands. */
        private fun firstGone(all: List<Filed>): Int {
            var first = 0
            var last = all.lastIndex
            while (first < last) {
                val middle = (first + last) / 2
                if (isAt(all, middle)) first = middle + 1 else last = middle
            }
            return first
        }

        private fun goOn(start: List<Filed>, total: Int) {
            var all = start
            var isWanted = show(all, total)
            while (isWanted && all.size < total) {
                val from = (all.size until total step PAGE).take(PARTS)
                val parts = atOnce(from.map { { patiently { ask(it, PAGE) } } }, SIDE_BY_SIDE)
                val more = parts.takeWhile { it.isSuccess }.flatMap { it.getOrThrow().items }.map(filed)
                all = all + more
                isWanted = show(all, total) && more.isNotEmpty()
                if (isWanted) file.add(more.map(::row))
                parts.firstOrNull { it.isFailure }?.getOrThrow()
            }
        }

        private fun write(all: List<Filed>) = synchronized(this@LibraryShelf) {
            if (mine == turn) file.write(all.map(::row))
        }

        /**
         * What was there stays on the screen until there is as much of the new.
         * False when nobody wants it any more.
         */
        private fun show(all: List<Filed>, total: Int): Boolean = synchronized(this@LibraryShelf) {
            if (mine == turn && (all.size >= now.items.size || all.size >= total)) {
                now = Now(all, total, isReading = true)
                changes.tell()
            }
            mine == turn
        }

        private fun finish(trouble: String?) = synchronized(this@LibraryShelf) {
            if (mine == turn) {
                // Spotify may count some that it does not give.
                now = Now(now.items, if (trouble == null) now.items.size else now.total, isReading = false, trouble)
                gaveUpAt = trouble?.let { clock() }
                if (trouble == null) {
                    readAt = clock()
                    whole = mine
                }
                changes.tell()
            }
        }
    }

    /** One of hundreds of questions may go wrong without ending it all. */
    private fun <T> patiently(question: () -> T): T {
        repeat(TRIES - 1) { before ->
            try {
                return question()
            } catch (e: SpotifyRefused) {
                if (!e.isPassing) throw e
                Log.d("Library", "asking again: ${e.why}")
                pause(BREATH_MS * (before + 1))
            }
        }
        return question()
    }

    companion object {
        /** As many as [row] has. */
        const val FIELDS = 7

        /** As many as Spotify gives at a time. */
        const val PAGE = 50
        private const val PARTS = 6
        private const val SIDE_BY_SIDE = 3
        private const val TRIES = 3
        private const val BREATH_MS = 2_000L
        private const val KEPT_MS = 60 * 60 * 1000L
        private const val REST_MS = 60 * 1000L

        /** With more gone than this, reading all of it again is as quick. */
        private const val MOST_GONE = 12

        private fun row(it: Filed) = with(it.kept) {
            listOf(uri, name, by, released, songs.toString(), artUrl, addedAt)
        }

        private fun kept(row: List<String>): Kept {
            val field = row.iterator()
            return Kept(
                uri = field.next(), name = field.next(), by = field.next(), released = field.next(),
                songs = field.next().toIntOrNull() ?: 0, artUrl = field.next(), addedAt = field.next()
            )
        }
    }
}
