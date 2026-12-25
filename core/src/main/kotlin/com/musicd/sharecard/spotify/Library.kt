package com.musicd.sharecard.spotify

import com.musicd.sharecard.Changes
import com.musicd.sharecard.discover.GenreLookup
import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.spotify.SpotifyLibrary.Shelf
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/** The person's library as it is shown: its shelves, in an order and a focus, with all of it searched. */
internal class Library(
    private val spotify: SpotifyLibrary,
    private val search: SpotifySearch,
    genres: GenreLookup,
    /** Where it is written down, or null to keep it in memory. */
    dir: File?,
    behind: (() -> Unit) -> Unit = { work -> thread(name = "sharecard-library", isDaemon = true) { work() } },
    pause: (Long) -> Unit = Thread::sleep,
    clock: () -> Long = System::currentTimeMillis
) {
    /** One look at a shelf: [items] in their order, out of [total], and in [note] what there is to say about it. */
    class Look(
        val items: List<Filed>, val total: Int, val note: String,
        /** Whether there will be more of it, or another order, and [have] is what to wait with for that. */
        val isMore: Boolean, val have: Int
    )

    private val changes = Changes()
    private val notes = AttemptLog(MAX_NOTES, "Library")
    private val filing = LibraryFiling(
        genres, TabFile(dir?.let { File(it, "music.tsv") }, LibraryFiling.FIELDS), changes, behind, pause, clock
    )

    private val shelves = Shelf.entries.associateWith { shelf ->
        val isAlbums = shelf == Shelf.ALBUMS
        LibraryShelf(
            shelf.wire, TabFile(dir?.takeIf { isAlbums }?.let { File(it, "albums.tsv") }, LibraryShelf.FIELDS),
            isNewestFirst = isAlbums, changes, notes, filed = { Filed(it, filing::of) }, behind, pause, clock
        ) { from, many -> spotify.part(shelf, from, many) }
    }

    /** Taken out here, and during which reading. The albums are looked through again before that is seen in them. */
    private val takenOut = ConcurrentHashMap<String, Int>()

    /** The last look, which somebody scrolling through it asks for again and again. */
    @Volatile private var last: Pair<Triple<Shelf, LibraryView, Int>, Look>? = null

    /**
     * What is known of a [shelf] now. With [have] it waits until that has changed, for as long as
     * [waitMs]. [again] has Spotify asked for changes, which else is done once an hour.
     */
    fun look(
        shelf: Shelf, view: LibraryView, have: Int?, again: Boolean, waitMs: Long,
        isFiled: Boolean = view.needsFiling
    ): Look {
        val reader = shelves.getValue(shelf)
        if (have == null) reader.open(again) else changes.after(have, waitMs)
        val seen = changes.now
        if (reader.now.isReading && reader.now.items.isEmpty()) changes.after(seen, waitMs)
        if (have == null && isFiled) filing.start(reader, again)
        // Before anything is looked at: what changes after this is waited for with it.
        val count = changes.now
        reader.now.trouble?.let { if (reader.now.items.isEmpty()) throw SpotifyRefused(it) }
        if (isFiled != view.needsFiling) return arranged(shelf, view, count, isFiled)
        val asked = Triple(shelf, view, count)
        last?.let { (of, look) -> if (of == asked) return look }
        return arranged(shelf, view, count, isFiled).also { last = asked to it }
    }

    private fun arranged(shelf: Shelf, view: LibraryView, count: Int, isFiled: Boolean): Look {
        val now = shelves.getValue(shelf).now
        val all = shown(shelf)
        val isFiling = isFiled && filing.isGoingOn
        val some = view.arrange(all, isFiling)
        val total = if (now.isWhole) all.size else now.total
        val note = listOfNotNull(reading(now, shelf, view), if (isFiled) filing(all) else null)
        return Look(some, total, note.joinToString(" "), now.isReading || isFiling, count)
    }

    private fun shown(shelf: Shelf): List<Filed> = shelves.getValue(shelf).now.items
        .filter { it.kept.name.isNotEmpty() && !isTakenOut(it.kept.uri) }.distinctBy { it.kept.uri }

    /** The first [many] albums of a [view], out of what is known now. Nobody is asked, and nothing looked up. */
    fun some(view: LibraryView, many: Int): List<Filed> =
        view.arrange(shown(Shelf.ALBUMS), beingFiled = true).take(many)

    /** What was played last, with whether it is in the library as far as that has been read. Null when not allowed. */
    fun played(): List<Pair<Filed, Boolean>>? {
        if (!spotify.tellsPlayed) return null
        val saved = shown(Shelf.ALBUMS).mapTo(HashSet()) { it.kept.uri }
        return spotify.played().map { Filed(it, filing::of) to (it.uri in saved) }
    }

    /** An album of Spotify's, with "Single" or "EP" where it is one, and whether it is saved. */
    class Elsewhere(val album: Filed, val kind: String, val isSaved: Boolean)

    /**
     * What Spotify has under these words from place [from] on, and whether there is more. What a
     * search of the library finds as well is left out: it is shown over these.
     */
    fun elsewhere(words: String, from: Int): Pair<List<Elsewhere>, Boolean> {
        val found = search.albums(words, from)
        val mine = shown(Shelf.ALBUMS)
        val saved = mine.mapTo(HashSet()) { it.kept.uri }
        val shown = LibraryView(find = words).arrange(mine, beingFiled = true).mapTo(HashSet()) { it.kept.uri }
        val others = found.albums.filter { (album, _) -> album.uri !in shown }
            .map { (album, kind) -> Elsewhere(Filed(album, filing::of), kind, album.uri in saved) }
            // The same record is there once for each label and country, and nothing on a tile tells them apart.
            .distinctBy { listOf(it.album.key, it.album.kept.released.take(YEAR), it.album.kept.songs, it.isSaved) }
        return others to found.isMore
    }

    /** How many albums there are of each genre, style and decade, by the names a focus has for them. */
    fun genres(have: Int?, waitMs: Long): Pair<Look, Map<String, Int>> {
        val look = look(Shelf.ALBUMS, LibraryView(), have, again = false, waitMs, isFiled = true)
        return look to look.items.flatMap { it.tokens() }.groupingBy { it }.eachCount()
    }

    private fun isTakenOut(uri: String) = takenOut[uri]?.let { it >= shelves.getValue(Shelf.ALBUMS).whole } == true

    private fun counted(some: Int, all: Int, shelf: Shelf) = "%,d of %,d %s.".format(Locale.US, some, all, shelf.wire)

    private fun reading(now: LibraryShelf.Now, shelf: Shelf, view: LibraryView): String? {
        val sofar = counted(now.items.size, now.total, shelf)
        return when {
            now.trouble != null && now.isWhole -> now.trouble
            now.trouble != null -> "Read so far: $sofar ${now.trouble.trimEnd('.')}. $AGAIN go on."
            now.isWhole || now.items.isEmpty() -> null
            view.find.isEmpty() -> "Reading your library: $sofar"
            else -> "Still reading, and only what is read can be found: $sofar"
        }
    }

    private fun filing(all: List<Filed>): String? {
        val left = all.count { it.known == null }
        return when {
            left == 0 -> null
            filing.isGoingOn ->
                "Looking up genres and dates: %,d to go, also while you are elsewhere.".format(Locale.US, left)
            else -> "%,d could not be looked up. $AGAIN try again.".format(Locale.US, left)
        }
    }

    val isAllowed: Boolean get() = spotify.isAllowed

    fun has(uri: String): Boolean? = spotify.has(uri)

    fun save(uri: String, saved: Boolean) {
        spotify.save(uri, saved)
        val albums = shelves.getValue(Shelf.ALBUMS)
        if (saved) takenOut.remove(uri) else takenOut[uri] = albums.turn
        albums.doubt()
        changes.tell()
    }

    /** Nothing of somebody who signed out stays here. */
    fun forget() {
        shelves.values.forEach(LibraryShelf::forget)
        filing.forget()
        takenOut.clear()
        last = null
    }

    fun attempts(): List<String> = notes.all() + spotify.attempts()

    private companion object {
        const val MAX_NOTES = 8
        const val YEAR = 4
        const val AGAIN = "Tap Sort, and then Look again, to"
    }
}
