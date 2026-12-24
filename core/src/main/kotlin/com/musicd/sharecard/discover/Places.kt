package com.musicd.sharecard.discover

import com.musicd.sharecard.discover.NewMusic.Pick
import com.musicd.sharecard.genre.Focus
import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.atOnce
import com.musicd.sharecard.library.interleave
import com.musicd.sharecard.library.recordKey
import com.musicd.sharecard.meta.RecordFacts
import java.time.LocalDate

/** One filling of the screen: what is asked for, what has been played, and what was [seen] before. */
internal class Look(
    val focus: Focus,
    val heard: List<PlayHistory.Heard>,
    val today: LocalDate,
    /** Which of its styles a whole genre begins with. */
    val turn: Int,
    val seen: Set<String>
) {
    private val played = heard.map { Normalize.act(it.artist) }.toSet()

    /** Whether every genre asked about was answered. */
    @Volatile var answered = true

    /** False when the years asked for are over, and what has just come out cannot be from them. */
    val wantsNew = focus.years.admit(today.toString())

    fun isPlayed(artist: String) = Normalize.act(artist) in played
}

/**
 * The places that Discover's records come from, each kept to the focus.
 *
 * [first] is what every one of them is asked for at the same time: as much as can be had for a
 * question or two. [further] is for a screen that is still not full.
 */
internal class Places(
    private val new: NewRecords,
    private val alike: Alike?,
    private val genres: GenreLookup?,
    private val catalogue: Catalogue?,
    private val facts: (PlayHistory.Heard) -> RecordFacts?,
    private val notes: AttemptLog
) {

    /** A question to each place, in the order of [NAMES]. */
    fun first(look: Look, catalogued: Iterator<List<Pick>>): List<() -> List<Pick>> = listOf(
        { if (look.wantsNew) inFocus(new.byActsLike(look.heard), look) else emptyList() },
        { nearWhatWasPlayed(look) },
        { nextOf(catalogued) },
        { newOfTheGenres(look, GENRE_DAYS) },
        { inFocus(new.reviewed(), look) }
    )

    /**
     * More, and from which place, each looked for only when it is asked for. A MusicBrainz that
     * does not answer is not asked again and again: everybody would wait for nothing.
     */
    fun further(look: Look, catalogued: Iterator<List<Pick>>): Sequence<Pair<Int, List<Pick>>> = sequence {
        while (look.answered && catalogued.hasNext()) yield(CATALOGUE to catalogued.next())
        for (played in lastOf(look.heard)) if (look.answered) yield(ALIKE to like(played, look, wide = true))
        if (look.answered) yield(GENRES to newOfTheGenres(look, GENRE_DAYS_AT_MOST))
        if (look.wantsNew) yield(NEW to inFocus(new.forEverybody(), look))
    }

    /** Records of the genres asked for, from any year, a helping at a time. */
    fun catalogued(look: Look): Iterator<List<Pick>> = catalogue?.picks(
        look.focus, look.turn, look.today.year,
        skip = { look.isPlayed(it.artist) },
        last = { recordKey(it.artist, it.album) in look.seen }
    ).orEmpty().map { shelf ->
        if (!shelf.whole) look.answered = false
        shelf.picks
    }.iterator()

    private fun nextOf(catalogued: Iterator<List<Pick>>) =
        if (catalogued.hasNext()) catalogued.next() else emptyList()

    /** What the card suggests for each of the last few records, in turn. */
    private fun nearWhatWasPlayed(look: Look): List<Pick> {
        val lists = atOnce(lastOf(look.heard).map { { like(it, look, wide = false) } })
        return interleave(lists.map { it.getOrDefault(emptyList()) })
    }

    private fun lastOf(heard: List<PlayHistory.Heard>) = heard.filter { it.album.isNotBlank() }.take(ALIKE_TO)

    private fun like(played: PlayHistory.Heard, look: Look, wide: Boolean): List<Pick> {
        val engine = alike ?: return emptyList()
        val records = if (wide) engine.to(played.album, played.artist) { facts(played) }
        else engine.nearest(played.album, played.artist) { facts(played) }
        return records.mapNotNull { record ->
            val fits = look.focus.isEmpty || look.focus.admits(record.tags) && look.focus.years.admit(record.released)
            val album = record.album?.takeIf { fits && !look.isPlayed(record.artist) } ?: return@mapNotNull null
            val why = "Similar to ${played.artist}"
            Pick(record.artist, album, record.released.orEmpty(), art = null, why = why, heard = false)
        }
    }

    /** New albums of the genres asked for, whoever made them. */
    private fun newOfTheGenres(look: Look, days: Long): List<Pick> {
        val focus = look.focus
        val lookup = genres ?: return emptyList()
        if (focus.with.isEmpty() || !look.wantsNew) return emptyList()
        return runCatching { lookup.newAlbums(focus, look.today.minusDays(days).toString(), look.today.toString()) }
            .onFailure {
                look.answered = false
                notes.note("genre search: no answer (${it.message})")
            }
            .getOrDefault(emptyList())
            .map {
                val why = "New in ${focus.nameFor(it.tags)}"
                Pick(it.artist, it.album, it.released, art = null, why = why, heard = false)
            }
    }

    /** The [picks] whose genre the focus lets in. */
    private fun inFocus(picks: List<Pick>, look: Look): List<Pick> {
        val focus = look.focus
        if (focus.isEmpty || picks.isEmpty()) return picks
        val known = genres?.of(picks.map { it.artist to it.album }).orEmpty()
        if (picks.any { it.key !in known }) look.answered = false
        return picks.filter { focus.admits(known[it.key]?.tags.orEmpty()) }
            .filter { focus.years.admit(known[it.key]?.released ?: it.plainlyNamed().released) }
            .also { notes.note("focus ${focus.key} -> ${it.size} of ${picks.size} kept") }
    }

    companion object {
        /** What each place is called in the diagnostics, in the order in which they take turns. */
        val NAMES = listOf(
            "new by acts like yours", "like what you played", "of the genres chosen", "new in the genres chosen",
            "reviewed lately"
        )
        private const val NEW = 0
        private const val ALIKE = 1
        private const val CATALOGUE = 2
        private const val GENRES = 3

        /** How far back a genre is searched: the second only when all the rest is not enough. */
        private const val GENRE_DAYS = 60L
        private const val GENRE_DAYS_AT_MOST = 180L

        /** How many of the records played last are followed up. Each is a question or two. */
        private const val ALIKE_TO = 3
    }
}
