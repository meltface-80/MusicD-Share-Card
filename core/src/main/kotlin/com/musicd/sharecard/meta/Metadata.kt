package com.musicd.sharecard.meta

import com.musicd.sharecard.library.AttemptLog
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.str
import com.musicd.sharecard.strOrNull
import okhttp3.OkHttpClient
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

    data class AlbumExtras(
        /** As precisely as it is known: "1991-09-23", "1991-09" or "1991". */
        val released: String? = null,
        val album: Bio? = null,
        val artist: Bio? = null,
        /** What the similar-artist lookup asks with; the date search finds it anyway. */
        val artistMbid: String? = null,
        /** One broad genre, as the card writes it: "Metal". */
        val genre: String? = null
    ) {
        val year: Int? get() = released?.take(4)?.toIntOrNull()
    }

    /*
     * The lines name their service, because they share a section of the report
     * with Pitchfork's and "nothing found" reads the same from all three.
     */
    private val notes = AttemptLog(MAX_NOTES, "Lookup")
    private val mbNote = { line: String -> notes.note("musicbrainz: $line") }
    private val wikiNote = { line: String -> notes.note("wikipedia: $line") }

    private val musicBrainzHost =
        JsonHost(http, userAgent, musicBrainzBase, MB_INTERVAL_MS, MB_TRIES, mbNote)
    internal val musicBrainz = MusicBrainz(musicBrainzHost, mbNote)
    private val wikipedia = Wikipedia(
        JsonHost(http, userAgent, wikipediaBase, WIKI_INTERVAL_MS, note = wikiNote), wikipediaBase, wikiNote
    )

    /** Kept across a restart, because filling it takes seconds. "Not found" is kept too. */
    private val cache = TtlCache<String, AlbumExtras>(
        CACHE_MS, CACHED, TtlCache.Persist(store, "extras", ::encode, ::decode)
    )

    /**
     * Asks about the first credited act. Roon credits an arranger beside the
     * artist, and no service knows an act called by both their names.
     */
    fun extras(title: String, credit: String): AlbumExtras {
        val artist = Normalize.primaryArtist(credit)
        val key = keyOf(title, artist) ?: return AlbumExtras()
        cache.peek(key)?.let { return it }

        var answered = true
        fun <T> part(ask: () -> T?): T? = try {
            ask()
        } catch (expected: NoAnswer) {
            answered = false
            null
        } catch (t: Throwable) {
            notes.note("a lookup for \"$title\" failed: $t")
            null
        }

        val release = part { musicBrainz.release(title, artist) }
        val extras = AlbumExtras(
            released = release?.released,
            album = part { wikipedia.album(title, artist) },
            artist = part { wikipedia.artist(artist, title) },
            artistMbid = release?.artistMbid,
            genre = release?.group?.let { part { musicBrainz.genre(it) } }
        )
        // A host that did not answer has not said there is nothing. Kept, one
        // busy moment would be a record with no date for a week.
        if (answered) cache.put(key, extras)
        return extras
    }

    /**
     * What [extras] would say without asking anybody, or null when this record
     * has not been looked up lately. The card is drawn from this at once, and
     * drawn again if the slow answer adds something.
     */
    fun cachedExtras(title: String, credit: String): AlbumExtras? {
        val key = keyOf(title, Normalize.primaryArtist(credit)) ?: return AlbumExtras()
        return cache.peek(key)
    }

    /**
     * MusicBrainz's answer to any question, null when it has none. Discover asks through
     * here, so that between them they keep to the one request a second it allows.
     */
    fun askMusicBrainz(path: String): JSONObject? = musicBrainzHost.get(path)

    /** The years some records, an album and its act each, first came out. Throws when it cannot ask. */
    fun originalYears(records: List<Pair<String, String>>): List<Int?> = musicBrainz.originalYears(records)

    /** The last few lookups and how each ended, for the diagnostics. */
    fun attempts(): List<String> = notes.all()

    /** Null when there is no name here to look anything up by. */
    private fun keyOf(title: String, artist: String): String? =
        (Normalize.text(title) + "||" + Normalize.text(artist)).takeIf { it != "||" }

    /** Only what the card uses is written down: not the artist's page, nor pictures. */
    private fun encode(extras: AlbumExtras): String = JSONObject()
        .put("v", SHAPE)
        .put("date", extras.released ?: JSONObject.NULL)
        .put("bio", extras.album?.description ?: JSONObject.NULL)
        .put("src", extras.album?.source ?: JSONObject.NULL)
        .put("url", extras.album?.url ?: JSONObject.NULL)
        .put("amb", extras.artistMbid ?: JSONObject.NULL)
        .put("genre", extras.genre ?: JSONObject.NULL)
        .toString()

    private fun decode(text: String): AlbumExtras? {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (json.optInt("v", 1) < SHAPE) return null
        return AlbumExtras(
            released = json.strOrNull("date"),
            album = json.strOrNull("bio")?.let { Bio(it, json.str("src"), json.strOrNull("url")) },
            artistMbid = json.strOrNull("amb"),
            genre = json.strOrNull("genre")
        )
    }

    private companion object {
        const val CACHE_MS = 7L * 24 * 60 * 60 * 1000
        const val CACHED = 512

        /** Enough for the card on screen and the one before it. */
        const val MAX_NOTES = 30

        /** MusicBrainz allows one request a second and enforces it. */
        const val MB_INTERVAL_MS = 1100L
        const val MB_TRIES = 3
        const val WIKI_INTERVAL_MS = 200L

        /**
         * Raised when what is already on disk should be looked up again: 2 for
         * dates that were a pressing's, 3 for whole dates, 4 for genres, 5 for one genre,
         * 6 for the record's own date and never another's.
         */
        const val SHAPE = 6
    }
}
