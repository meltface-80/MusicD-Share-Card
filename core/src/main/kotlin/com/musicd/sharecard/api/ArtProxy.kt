package com.musicd.sharecard.api

import com.musicd.sharecard.Log
import com.musicd.sharecard.meta.TtlCache
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI

/**
 * The cover, fetched from the player and served from here.
 *
 * The card is drawn on a canvas and read back, which a browser refuses once the
 * canvas has drawn an image from another origin. Players send no CORS header, so
 * the picture has to come from this server.
 */
class ArtProxy(
    private val http: OkHttpClient,
    /** Hosts this household's sources vouch for, the only LAN ones allowed. */
    private val knownPlayers: () -> Collection<String> = { emptyList() }
) {

    /**
     * Sized for a screenful of Discover sleeves and the card together, or every
     * visit would evict what the last one fetched. In memory only: pictures are
     * large and cheap to fetch again.
     */
    private val cache = TtlCache<String, Art>(CACHE_MS, 32)

    class Art(val bytes: ByteArray, val contentType: String)

    /**
     * Fetches [url], or answers from the cache. The URL arrives as a parameter
     * from anybody on the LAN, so [isAllowed] decides before anything is opened.
     */
    fun fetch(url: String): Art? {
        if (!isAllowed(url)) {
            Log.w(TAG, "refusing to fetch $url")
            note("$url -> REFUSED: not a known player, and not public https")
            return null
        }
        cache.peek(url)?.let { return it }

        val request = Request.Builder().url(url).header("Connection", "close").build()
        return try {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.d(TAG, "$url -> ${response.code}")
                    note("$url -> HTTP ${response.code}")
                    return null
                }
                val body = response.body ?: return null
                val bytes = body.bytes()
                if (bytes.isEmpty() || bytes.size > MAX_BYTES) {
                    Log.d(TAG, "$url -> ${bytes.size} bytes, ignored")
                    note("$url -> ${bytes.size} bytes, ignored")
                    return null
                }
                val type = body.contentType()?.toString()?.takeIf { it.startsWith("image/") }
                    ?: "image/jpeg"
                note("$url -> ${bytes.size} bytes, $type")
                Art(bytes, type).also { cache.put(url, it) }
            }
        } catch (e: Exception) {
            Log.d(TAG, "$url failed: ${e.message}")
            note("$url -> ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    /**
     * What became of the last few covers, for /api/debug. A card without a sleeve
     * looks the same whether the host was refused, the server answered 404 or the
     * bytes were not an image.
     */
    fun attempts(): List<String> = synchronized(notes) { notes.toList() }

    private fun note(line: String) {
        synchronized(notes) {
            notes += line
            while (notes.size > MAX_NOTES) notes.removeAt(0)
        }
    }

    private val notes = ArrayList<String>()

    /**
     * Two ways in and no others: a known player, or a provably public https host.
     *
     * Not "looks local", which would let a request reach loopback or a cloud
     * metadata address, and would refuse the public CDN links services really use.
     */
    internal fun isAllowed(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host?.takeIf { it.isNotEmpty() } ?: return false

        if (host in knownPlayers()) return true

        return scheme == "https" && isPublicHost(host)
    }

    /**
     * Provably public, not merely "not recognised as private". Anything numeric
     * must be a clean, unambiguous, public dotted quad: "0177.0.0.1" is octal for
     * loopback. A name gets the benefit of the doubt, because CDNs use names.
     */
    internal fun isPublicHost(host: String): Boolean {
        val h = host.trim().trim('[', ']').lowercase()
        if (h.isEmpty()) return false

        // IPv6 has too many ways to spell loopback, and no music service needs it.
        if (h.contains(':')) return false

        val looksNumeric = h.all { it.isDigit() || it == '.' }
        if (!looksNumeric) return true

        val (a, b) = octetsOf(h) ?: return false
        return when {
            isPrivateHost(h) -> false
            a == 0 -> false                        // "this network"
            a >= 224 -> false                      // multicast and reserved
            a == 100 && b in 64..127 -> false      // carrier-grade NAT
            a == 198 && b in 18..19 -> false       // benchmarking
            else -> true
        }
    }

    /**
     * On the local network, loopback or link-local. Judged on the text: a name
     * resolved here could resolve to a different address when it is fetched.
     */
    internal fun isPrivateHost(host: String): Boolean {
        val h = host.trim().trim('[', ']').lowercase()
        if (h in LOOPBACK_NAMES || h.startsWith("fe80:")) return true
        val (a, b) = octetsOf(h) ?: return false
        return when {
            a == 10 -> true                       // 10.0.0.0/8
            a == 127 -> true                      // loopback
            a == 172 && b in 16..31 -> true       // 172.16.0.0/12
            a == 192 && b == 168 -> true          // 192.168.0.0/16
            a == 169 && b == 254 -> true          // link-local
            else -> false
        }
    }

    /**
     * The four numbers of an unambiguous IPv4 address, or null. "010" is octal to
     * some resolvers and decimal to others, so it is not guessed at.
     */
    private fun octetsOf(host: String): List<Int>? {
        val parts = host.split('.')
        if (parts.size != 4 || parts.any { it.length > 1 && it.startsWith("0") }) return null
        return parts.mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
            .takeIf { it.size == 4 }
    }

    private companion object {
        val LOOPBACK_NAMES = setOf("localhost", "::1", "0:0:0:0:0:0:0:1")
        const val TAG = "Art"

        /** Long enough that leaving Discover and coming back costs nothing. */
        const val CACHE_MS = 30L * 60 * 1000

        /** A sleeve. Anything larger is not one. */
        const val MAX_BYTES = 12 * 1024 * 1024

        /** Enough to cover a card and the grid behind it. */
        const val MAX_NOTES = 12
    }
}
