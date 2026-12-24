package com.musicd.sharecard.http

class Request(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: ByteArray,
    val keepAlive: Boolean,
    /**
     * Who is asking. Trust turns on whether this is loopback, so it comes from the
     * socket and never from a header, which any client could set.
     */
    val remoteAddress: String = HttpServer.LOOPBACK
) {
    val bodyText: String get() = body.toString(Charsets.UTF_8)

    /** A parameter from the query string, or null when it is absent or empty. */
    fun param(name: String): String? = query[name]?.takeIf { it.isNotEmpty() }
}

class Response(
    val status: Int,
    val contentType: String,
    val body: ByteArray,
    val headers: Map<String, String> = emptyMap()
) {
    companion object {
        fun json(status: Int, json: String) =
            Response(status, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))

        fun text(status: Int, text: String) =
            Response(status, "text/plain; charset=utf-8", text.toByteArray(Charsets.UTF_8))

        fun bytes(
            status: Int,
            contentType: String,
            body: ByteArray,
            headers: Map<String, String> = emptyMap()
        ) = Response(status, contentType, body, headers)

        fun notFound() = json(404, """{"error":"Not found"}""")
    }
}
