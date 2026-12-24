package com.musicd.sharecard

import com.musicd.sharecard.discover.Alike
import com.musicd.sharecard.discover.Editorial
import com.musicd.sharecard.discover.GenreLookup
import com.musicd.sharecard.discover.NewMusic
import com.musicd.sharecard.discover.PlayHistory
import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.Similar
import okhttp3.OkHttpClient
import org.json.JSONObject

/**
 * Answers of ListenBrainz and Deezer for the Discover tests, with the fields the real
 * ones carry, and a [NewMusic] that reads them without a socket.
 */
internal object NewMusicFixtures {

    /** Acts really played, whose tiles say "Because you played X". */
    fun heard(vararg acts: String): List<NewMusic.Seed> =
        acts.map { NewMusic.Seed(it, it, played = true) }

    /** An act reached by similarity, credited to the act that led to it. */
    fun like(act: String, because: String) = NewMusic.Seed(act, because, played = false)

    /** A ListenBrainz window with a record by Slint, one by Björk and a stranger's. */
    val fresh = """
        {"payload":{"releases":[
          {"artist_credit_name":"Slint","release_name":"Spiderland II",
           "release_date":"2026-09-11","release_group_primary_type":"Album",
           "caa_id":12345,"caa_release_mbid":"aaaa-bbbb-cccc-dddd"},
          {"artist_credit_name":"Some Stranger","release_name":"Their Record",
           "release_date":"2026-09-12","release_group_primary_type":"Album",
           "caa_id":999,"caa_release_mbid":"eeee-ffff"},
          {"artist_credit_name":"Björk","release_name":"New One",
           "release_date":"2026-09-13","release_group_primary_type":"Album"}
        ]}}
    """.trimIndent()

    /** One act with a release of every type. The single is listed before the album. */
    val mixedWindow = """
        {"payload":{"releases":[
          {"artist_credit_name":"Slint","release_name":"A Single",
           "release_group_primary_type":"Single"},
          {"artist_credit_name":"Slint","release_name":"An EP",
           "release_group_primary_type":"EP"},
          {"artist_credit_name":"Slint","release_name":"A Broadcast",
           "release_group_primary_type":"Broadcast"},
          {"artist_credit_name":"Slint","release_name":"Untyped"},
          {"artist_credit_name":"Slint","release_name":"An Album",
           "release_group_primary_type":"Album"}
        ]}}
    """.trimIndent()

    /** Deezer's list of new releases. */
    val editorial = """
        {"data":[
          {"title":"Out Now","release_date":"2026-09-12","record_type":"album",
           "artist":{"name":"Somebody Else"},
           "cover_xl":"https://e-cdns-images.dzcdn.net/images/cover/xl.jpg"},
          {"title":"No Artist Object","record_type":"album"},
          {"title":"Small Cover Only","artist":{"name":"Another Act"},
           "record_type":"album",
           "cover":"https://e-cdns-images.dzcdn.net/images/cover/small.jpg"}
        ]}
    """.trimIndent()

    /**
     * A [NewMusic] whose requests are answered from [answers], by a part of the URL.
     *
     * The parts are paths and not hosts, because two of the requests go to Deezer. A
     * URL that matches none is answered with the empty string: null would let the real
     * request through. [asked] collects every URL.
     */
    fun newMusic(
        history: PlayHistory,
        answers: Map<String, String>,
        press: Editorial? = null,
        asked: MutableList<String>? = null,
        musicBrainz: ((String) -> JSONObject?)? = null,
        alike: Alike? = null
    ) = NewMusic(
        http = OkHttpClient(),
        userAgent = "test",
        history = history,
        editorial = press,
        genres = musicBrainz?.let { GenreLookup(it) },
        alike = alike,
        fetchText = { url ->
            asked?.let { synchronized(it) { it.add(url) } }
            answerFor(url, answers)
        },
        today = { "2026-09-14" }
    )

    /** Records like a record, with nobody to ask but what is on [shelf]. */
    fun alike(shelf: CacheStore) =
        Alike(Similar(OkHttpClient(), "test", NOWHERE, NOWHERE), GenreLookup({ null }), shelf)

    /** An address nothing listens at. */
    private const val NOWHERE = "http://127.0.0.1:1"

    /** The review feeds, answered from [answers] in the same way. */
    fun press(answers: Map<String, String>) = Editorial(
        http = OkHttpClient(),
        userAgent = "test",
        fetchText = { url -> answerFor(url, answers) }
    )

    private fun answerFor(url: String, answers: Map<String, String>): String =
        answers.entries.firstOrNull { url.contains(it.key) }?.value ?: ""
}
