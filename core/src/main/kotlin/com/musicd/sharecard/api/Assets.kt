package com.musicd.sharecard.api

/** Where the bundled page comes from: the APK's assets, or a map in a test. */
fun interface Assets {
    /** The file's bytes, or null when the path is not in the bundle. */
    fun open(path: String): ByteArray?
}

/** Content types for the kinds of file the bundle contains. */
object MimeTypes {
    fun of(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "html" -> "text/html; charset=utf-8"
        "js" -> "application/javascript; charset=utf-8"
        "css" -> "text/css; charset=utf-8"
        "json" -> "application/json; charset=utf-8"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "ico" -> "image/x-icon"
        "woff2" -> "font/woff2"
        else -> "application/octet-stream"
    }
}
