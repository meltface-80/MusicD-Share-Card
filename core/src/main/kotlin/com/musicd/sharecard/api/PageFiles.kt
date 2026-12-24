package com.musicd.sharecard.api

import com.musicd.sharecard.http.HttpWire
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * The page itself: the files bundled with the app.
 *
 * They change with an update and not with their URL, so a browser may keep a copy
 * but must ask before every use. That is `no-cache` (`no-store` would forbid the
 * copy), and the ETag makes asking cost a 304 with no body.
 */
internal class PageFiles(private val assets: Assets) {

    /** One tag per file. The bundle cannot change while the process lives. */
    private val etags = ConcurrentHashMap<String, String>()

    fun serve(request: Request): Response {
        val path = request.path
        val file = PAGES[path] ?: HttpWire.decodePath(path.trimStart('/'))

        // The path comes off the network and must not name a file outside.
        if (file.split('/').any { it == ".." || it == "." }) return Response.notFound()

        // A tag already known costs neither a read nor a hash.
        val held = request.headers["if-none-match"]
        etags[file]?.let { known -> if (held == known) return notModified(file, known) }

        val bytes = assets.open(file) ?: return Response.notFound()
        val etag = etags.getOrPut(file) { tagFor(bytes) }
        if (held == etag) return notModified(file, etag)
        return Response.bytes(200, MimeTypes.of(file), bytes, cacheHeaders(etag))
    }

    private fun notModified(file: String, etag: String) =
        Response(304, MimeTypes.of(file), ByteArray(0), cacheHeaders(etag))

    private fun cacheHeaders(etag: String) = mapOf("Cache-Control" to "no-cache", "ETag" to etag)

    /** Over the bytes, because two builds of one version would share its number. */
    private fun tagFor(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = StringBuilder(32)
        for (i in 0 until 16) hex.append("%02x".format(digest[i]))
        return "\"$hex\""
    }

    private companion object {
        /** `/spotify` is where Spotify sends the browser back to after a sign-in. */
        val PAGES = mapOf("" to "index.html", "/" to "index.html", "/spotify" to "spotify.html")
    }
}
