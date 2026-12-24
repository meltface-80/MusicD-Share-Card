package com.musicd.sharecard.meta

import com.musicd.sharecard.library.Normalize
import java.net.URLEncoder
import java.util.Locale

/**
 * Links out to the streaming services, for the record on the card.
 *
 * Each is the service's own search, filled in: a link to the album itself needs the
 * service's id for it, and all that is known here is two names. The page therefore says
 * "Find on" and never "Open in".
 *
 * They are https links and not schemes such as spotify://, because an https link opens
 * the app where it is installed and the web player where it is not.
 *
 * Mind the host. An app can claim every path on one, and if it has no screen for the
 * path it opens on its home screen, as if the link did nothing. What a host's app
 * claims is in its /.well-known/assetlinks.json and /.well-known/apple-app-site-association.
 */
object StreamingLinks {

    /** One service, ready for the page to draw. */
    data class Link(val service: String, val name: String, val url: String)

    /** One service with no record in mind, for the settings screen to list. */
    data class Service(val service: String, val name: String)

    /**
     * Every service this app knows, in the order the page shows them. A service added
     * here needs its link in [forAlbum] as well; a test holds the two together.
     */
    private val NAMES = linkedMapOf(
        "qobuz" to "Qobuz",
        "tidal" to "TIDAL",
        "spotify" to "Spotify",
        "apple" to "Apple Music",
        "amazon" to "Amazon Music",
        "deezer" to "Deezer",
        "bandcamp" to "Bandcamp"
    )

    fun services(): List<Service> = NAMES.map { (id, name) -> Service(id, name) }

    private fun named(id: String, url: String) = Link(id, NAMES.getValue(id), url)

    /**
     * A link for every service, or none when there is nothing worth searching for.
     *
     * The shapes of the links are tested; which app answers which has not been tried on
     * a phone for all of them. Where there is a choice:
     *
     *  - Spotify, Amazon Music and Deezer take the query as part of the path.
     *  - Apple Music has no country in it, because Apple adds the visitor's own.
     *  - TIDAL's apps claim /search. If one ever opens on its home screen instead,
     *    noapp=true is TIDAL's own way to ask for the browser.
     *  - Bandcamp's item_type=a keeps the results to albums.
     */
    fun forAlbum(
        artist: String?,
        album: String,
        locale: Locale = Locale.getDefault()
    ): List<Link> {
        val query = searchQuery(artist, album) ?: return emptyList()
        return listOf(
            named("qobuz", QOBUZ + storefront(locale) + "/search/?q=" + query),
            named("tidal", "https://tidal.com/search?q=$query"),
            named("spotify", "https://open.spotify.com/search/$query"),
            named("apple", "https://music.apple.com/search?term=$query"),
            named("amazon", "https://music.amazon.com/search/$query"),
            named("deezer", "https://www.deezer.com/search/$query"),
            named("bandcamp", "https://bandcamp.com/search?q=$query&item_type=a")
        )
    }

    /**
     * Qobuz's search is at "/<storefront>/search/?q=", and is a 404 without a real
     * storefront. It is www and not open.qobuz.com, whose every link the app takes
     * although it has no screen for a search.
     */
    private const val QOBUZ = "https://www.qobuz.com/"

    /**
     * The Qobuz storefront for a device set to [locale]: the one for its country and
     * language, or any in its country, or us-en, which is where qobuz.com sends a
     * visitor it cannot place.
     */
    internal fun storefront(locale: Locale): String {
        val country = locale.country.lowercase(Locale.ROOT)
        if (country.isEmpty()) return DEFAULT_STORE
        val exact = "$country-${locale.language.lowercase(Locale.ROOT)}"
        if (exact in STOREFRONTS) return exact
        return STOREFRONTS.firstOrNull { it.startsWith("$country-") } ?: DEFAULT_STORE
    }

    /**
     * "artist album", encoded, or null when there is nothing worth searching.
     *
     * Only the first credited act goes in, because no service has an act called "Stan
     * Getz / Cal Tjader". That comes before the slashes are replaced, as a slash between
     * spaces is what separates two names.
     *
     * A space is %20 and not "+", which in a path is searched for as a plus. A slash
     * becomes a space, because Qobuz decodes an encoded one back into its path and
     * answers "AC/DC" with a 404.
     */
    internal fun searchQuery(artist: String?, album: String): String? {
        val act = Normalize.primaryArtist(artist)
        val words = "$act $album".replace(SLASH, " ").trim().replace(WHITESPACE, " ")
        if (words.isEmpty()) return null
        return URLEncoder.encode(words, "UTF-8").replace("+", "%20")
    }

    private const val DEFAULT_STORE = "us-en"

    /** Every storefront Qobuz has. Anything else is a 404. */
    private val STOREFRONTS = listOf(
        "ar-es", "at-de", "au-en", "be-fr", "be-nl", "br-pt", "ca-en", "ca-fr",
        "ch-de", "ch-fr", "cl-es", "co-es", "de-de", "dk-en", "es-es", "fi-en",
        "fr-fr", "gb-en", "ie-en", "it-it", "jp-ja", "lu-de", "lu-fr", "mx-es",
        "nl-nl", "no-en", "nz-en", "pt-pt", "se-en", "us-en"
    )

    private val SLASH = Regex("[/\\\\]")
    private val WHITESPACE = Regex("\\s+")
}
