package com.musicd.sharecard.spotify

import com.musicd.sharecard.Changes
import com.musicd.sharecard.Log
import com.musicd.sharecard.discover.GenreLookup
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * What kind of music the albums of a library are and when they first came out. Spotify says neither,
 * so MusicBrainz is asked, dozens of albums in one question. That takes half an hour for many
 * thousands, so it is done behind the screens, only once somebody wants to know, and written down.
 */
internal class LibraryFiling(
    private val genres: GenreLookup,
    private val file: TabFile,
    private val changes: Changes,
    private val behind: (() -> Unit) -> Unit,
    private val pause: (Long) -> Unit = Thread::sleep,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val book: MutableMap<String, Known> by lazy { ConcurrentHashMap(read()) }

    fun of(key: String): Known? = book[key]

    @Volatile var isGoingOn = false
        private set

    /** When nobody answered any more. It is not tried again at every touch of the screen. */
    private var gaveUpAt: Long? = null

    /** Everything was forgotten when it is not the one that a question began with. */
    private var turn = 0

    /**
     * Has everything looked up that [shelf] has and nobody knows of yet, also what is still to be
     * read. [again] is somebody asking for it, who is not told to wait.
     */
    fun start(shelf: LibraryShelf, again: Boolean) {
        if (isWanted(shelf, again)) behind { fileAll(shelf) }
    }

    @Synchronized
    private fun isWanted(shelf: LibraryShelf, again: Boolean): Boolean {
        val isResting = !again && gaveUpAt?.let { clock() - it < REST_MS } == true
        val now = shelf.now
        if (isGoingOn || isResting || !now.isReading && now.items.all { it.known != null }) return false
        isGoingOn = true
        gaveUpAt = null
        changes.tell()
        return true
    }

    @Synchronized
    fun forget() {
        turn++
        gaveUpAt = null
        book.clear()
        file.delete()
    }

    private fun fileAll(shelf: LibraryShelf) {
        try {
            var failures = 0
            while (failures < MOST_FAILURES) {
                val now = shelf.now
                // What a reissue is a reissue of comes first: without that it has no date at all.
                val left = now.items.filter { it.known == null }.sortedBy { !it.isEdition }
                if (left.isEmpty() && !now.isReading) return
                val isAnswered = left.isEmpty() || ask(left.distinctBy { it.key }.take(GenreLookup.AT_ONCE))
                failures = if (isAnswered) 0 else failures + 1
                // Others ask there as well, for a card somebody waits for, and one at a time is answered.
                pause(if (isAnswered) BREATH_MS else TROUBLE_MS)
            }
            synchronized(this) { gaveUpAt = clock() }
        } catch (t: Throwable) {
            Log.w("Library", "could not look the albums up: $t")
        } finally {
            isGoingOn = false
            changes.tell()
        }
    }

    private fun ask(some: List<Filed>): Boolean {
        val mine = synchronized(this) { turn }
        val found = genres.of(some.map { it.recordName })
        synchronized(this) { if (mine == turn) remember(found) }
        changes.tell()
        return found.isNotEmpty()
    }

    private fun remember(found: Map<String, GenreLookup.Known>) {
        val today = TimeUnit.MILLISECONDS.toDays(clock()).toString()
        file.add(found.map { (key, it) -> listOf(key, it.released.orEmpty(), it.tags.joinToString(TAGS), today) })
        for ((key, it) in found) book[key] = Known(it.tags, it.released)
    }

    /** What nobody had a word for is asked about again some day: people go on filling MusicBrainz in. */
    private fun read(): Map<String, Known> {
        val old = TimeUnit.MILLISECONDS.toDays(clock()) - UNTAGGED_DAYS
        return file.read().filter { row -> row[TAGGED].isNotEmpty() || (row[DAY].toLongOrNull() ?: 0) > old }
            .associate { (key, released, tags) ->
                key to Known(tags.split(TAGS).filter { it.isNotEmpty() }, released.ifEmpty { null })
            }
    }

    companion object {
        /** An album's name, its first day, its tags and the day somebody asked. */
        const val FIELDS = 4
        private const val TAGGED = 2
        private const val DAY = 3
        private const val TAGS = ","
        private const val UNTAGGED_DAYS = 90L
        private const val MOST_FAILURES = 3
        private const val BREATH_MS = 1_000L
        private const val TROUBLE_MS = 10_000L
        private const val REST_MS = 60_000L
    }
}
