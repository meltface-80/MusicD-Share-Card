package com.musicd.sharecard.meta

import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.Once
import com.musicd.sharecard.library.atOnce
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * The facts the card carries that a player does not know: when the record came
 * out and what kind of music it is, from MusicBrainz, and the write-up, from
 * Wikipedia. Neither needs a key or an account.
 */
class Metadata(
    http: OkHttpClient,
    userAgent: String,
    store: CacheStore = CacheStore.NONE,
    /** The two hosts are parameters so a test can answer in their place. */
    musicBrainzBase: String = "https://musicbrainz.org",
    wikipediaBase: String = "https://en.wikipedia.org"
) {

    /** [image] is the article's lead picture, absent for most albums. */
    data class Bio(
        val description: String,
        val source: String,
        val url: String?,
        val image: String? = null
    )

    /** All that is known about a record. [whole] when everybody has answered. */
    data class AlbumExtras(
        val record: RecordFacts = RecordFacts(),
        val album: Bio? = null,
        val artist: Bio? = null,
        val whole: Boolean = true
    ) {
        val released: String? get() = record.released
        val genre: String? get() = record.genre
        val artistMbid: String? get() = record.artistMbid
        val year: Int? get() = record.year
    }

    /** What Wikipedia has written about a record and about its act. */
    private class Words(val album: Bio?, val artist: Bio?)

    /*
     * The lines name their service, because they share a section of the report
     * with Pitchfork's and "nothing found" reads the same from all three.
     */
    private val notes = AttemptLog(MAX_NOTES, "Lookup")
    private val mbNote = { line: String -> notes.note("musicbrainz: $line") }
    private val wikiNote = { line: String -> notes.note("wikipedia: $line") }

    private val musicBrainzHost =
        JsonHost(http, userAgent, musicBrainzBase, MB_INTERVAL_MS, MB_AGAIN, mbNote)
    internal val musicBrainz = MusicBrainz(musicBrainzHost, mbNote)
    private val wikipedia = Wikipedia(
        JsonHost(http, userAgent, wikipediaBase, WIKI_INTERVAL_MS, note = wikiNote), wikipediaBase, wikiNote
    )

    /*
     * Kept across a restart, because filling them takes seconds. "Not found" is kept too. Each has
     * its own shelf: MusicBrainz is often busy, and what Wikipedia said is no less true for it.
     */
    private val facts =
        Part(TtlCache(CACHE_MS, CACHED, TtlCache.Persist(store, "extras", ::encodeFacts, ::decodeFacts)))
    private val words =
        Part(TtlCache(CACHE_MS, CACHED, TtlCache.Persist(store, "words", ::encodeWords, ::decodeWords)))

    /** Asks everybody who does not know the record yet, all at the same time. */
    fun extras(title: String, credit: String): AlbumExtras {
        val answers = atOnce(listOf<() -> Any?>({ record(title, credit) }, { wordsOn(title, credit) }))
        return extrasOf(answers[0].getOrNull() as RecordFacts?, answers[1].getOrNull() as Words?)
    }

    /** What MusicBrainz says of a record, or null when it did not answer. */
    fun record(title: String, credit: String): RecordFacts? =
        facts.of(title, credit) { artist -> musicBrainz.release(title, artist) }

    /** The words about the record are what the card shows, so they do not wait on those about the act. */
    private fun wordsOn(title: String, credit: String): Words? = words.of(title, credit) { artist ->
        val (album, act) = atOnce(listOf({ wikipedia.album(title, artist) }, { wikipedia.artist(artist, title) }))
        Words(album.getOrThrow(), act.getOrNull())
    }

    /**
     * What [extras] would say without asking anybody, or null when nobody has been asked about
     * this record lately. The card is drawn from this at once, and drawn again if a slow answer
     * adds something.
     */
    fun cachedExtras(title: String, credit: String): AlbumExtras? {
        val record = facts.known(title, credit)
        val written = words.known(title, credit)
        return if (record == null && written == null) null else extrasOf(record, written)
    }

    private fun extrasOf(record: RecordFacts?, words: Words?) = AlbumExtras(
        record ?: RecordFacts(), words?.album, words?.artist, whole = record != null && words != null
    )

    /** What one service says of each record, on its [shelf]. */
    private inner class Part<T : Any>(private val shelf: TtlCache<String, T>) {

        private val asking = Once<String, T?>()

        fun known(title: String, credit: String): T? = shelf.peek(keyOf(title, credit))

        /**
         * Null when there was no answer. A host that did not answer has not said that there is
         * nothing: kept, one busy moment would be a record with no date for a week.
         */
        fun of(title: String, credit: String, ask: (artist: String) -> T): T? {
            val key = keyOf(title, credit)
            return shelf.peek(key) ?: asking.get(key) {
                try {
                    shelf.peek(key) ?: ask(Normalize.primaryArtist(credit)).also { shelf.put(key, it) }
                } catch (expected: NoAnswer) {
                    null
                } catch (t: Throwable) {
                    notes.note("a lookup for \"$title\" failed: $t")
                    null
                }
            }
        }

        /**
         * By the first credited act, who is also the one asked about. Roon credits an arranger
         * beside the artist, and no service knows an act called by both their names.
         */
        private fun keyOf(title: String, credit: String): String =
            Normalize.text(title) + "||" + Normalize.text(Normalize.primaryArtist(credit))
    }

    /**
     * MusicBrainz's answer to any question, null when it has none. Discover asks through
     * here, so that between them they keep to the one request a second it allows.
     */
    fun askMusicBrainz(path: String): JSONObject? = musicBrainzHost.get(path)

    /** The last few lookups and how each ended, for the diagnostics. */
    fun attempts(): List<String> = notes.all()

    private fun encodeFacts(record: RecordFacts): String = JSONObject()
        .put("v", SHAPE)
        .put("date", record.released ?: JSONObject.NULL)
        .put("amb", record.artistMbid ?: JSONObject.NULL)
        .put("genre", record.genre ?: JSONObject.NULL)
        .put("tags", JSONArray(record.tags))
        .toString()

    private fun decodeFacts(text: String): RecordFacts? {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (json.optInt("v", 1) < SHAPE) return null
        // Missing from what an older version wrote.
        val tags = json.optJSONArray("tags") ?: JSONArray()
        return RecordFacts(
            json.strOrNull("date"), json.strOrNull("amb"), json.strOrNull("genre"),
            (0 until tags.length()).map { tags.getString(it) }
        )
    }

    /** Only what the card uses is written down, and so no pictures. */
    private fun encodeWords(words: Words): String = JSONObject()
        .put("album", words.album?.let(::encodeBio) ?: JSONObject.NULL)
        .put("artist", words.artist?.let(::encodeBio) ?: JSONObject.NULL)
        .toString()

    private fun encodeBio(bio: Bio) = JSONObject()
        .put("bio", bio.description).put("src", bio.source).put("url", bio.url ?: JSONObject.NULL)

    private fun decodeWords(text: String): Words? {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        fun bio(name: String) = json.optJSONObject(name)?.let { Bio(it.str("bio"), it.str("src"), it.strOrNull("url")) }
        return Words(bio("album"), bio("artist"))
    }

    private companion object {
        const val CACHE_MS = 7L * 24 * 60 * 60 * 1000
        const val CACHED = 512

        /** Enough for the card on screen and the one before it. */
        const val MAX_NOTES = 30

        /** MusicBrainz allows one request a second and enforces it. */
        const val MB_INTERVAL_MS = 1100L

        /**
         * Seen: it turns two searches in three away, whoever asks, and says so in 50 ms. On a bad
         * day it leaves one hanging for ten seconds as well.
         */
        val MB_AGAIN = JsonHost.Again(tries = 8, withinMs = 8_000, eachMs = 4_000)
        const val WIKI_INTERVAL_MS = 200L

        /**
         * Raised when what is already on disk should be looked up again: 2 for
         * dates that were a pressing's, 3 for whole dates, 4 for genres, 5 for one genre,
         * 6 for the record's own date and never another's, 7 for sleeves that leave the
         * act's "The" out, which had been found nowhere.
         */
        const val SHAPE = 7
    }
}
