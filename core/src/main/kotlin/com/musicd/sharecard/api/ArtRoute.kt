package com.musicd.sharecard.api

import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import java.net.URLEncoder

/**
 * The page's own address for a picture at [url]. The only place that builds one,
 * so the parameter it writes is always the one [ArtRoute] reads.
 */
internal fun artLink(url: String): String =
    "/api/art?u=" + URLEncoder.encode(url, "UTF-8").replace("+", "%20")

/** Serves covers through [ArtProxy], which decides what may be fetched. */
internal class ArtRoute(private val art: ArtProxy) {

    fun picture(request: Request): Response {
        val url = request.param("u") ?: return Json.error(400, "No picture asked for.")
        val picture = art.fetch(url) ?: return Json.error(404, "No cover.")
        // Safe to hold briefly: the URL carries the player's own version stamp.
        return Response.bytes(
            200, picture.contentType, picture.bytes,
            mapOf("Cache-Control" to "private, max-age=300")
        )
    }
}
