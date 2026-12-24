package com.musicd.sharecard.http

import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** HTTP/1.1 on the wire: a [Request] read off a socket, a [Response] written to it. */
internal object HttpWire {

    private const val MAX_HEADER_BYTES = 32 * 1024
    private const val MAX_BODY_BYTES = 4 * 1024 * 1024

    /**
     * RFC 1123 in GMT, the only format HTTP allows here. One per thread, because
     * SimpleDateFormat is not thread safe.
     */
    private val HTTP_DATE = ThreadLocal.withInitial {
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("GMT") }
    }

    private fun httpDate(): String = HTTP_DATE.get().format(Date())

    /** A request this server will not read, and the status that says so. */
    class HttpError(val status: Int, message: String) : IOException(message)

    /** The next request on a connection, or null at a clean end of stream. */
    fun readRequest(input: InputStream, remote: String): Request? {
        val line = readLine(input) ?: return null
        if (line.isEmpty()) return null

        val parts = line.split(' ')
        if (parts.size < 3) throw HttpError(400, "Malformed request line")
        val method = parts[0].uppercase()
        val target = parts[1]

        val headers = HashMap<String, String>()
        var headerBytes = line.length
        while (true) {
            val h = readLine(input) ?: throw HttpError(400, "Truncated headers")
            if (h.isEmpty()) break
            headerBytes += h.length
            if (headerBytes > MAX_HEADER_BYTES) throw HttpError(431, "Headers too large")
            val colon = h.indexOf(':')
            if (colon <= 0) continue
            headers[h.substring(0, colon).lowercase()] = h.substring(colon + 1).trim()
        }

        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length > MAX_BODY_BYTES) throw HttpError(413, "Body too large")
        val body = if (length > 0) ByteArray(length).also { readFully(input, it) } else ByteArray(0)

        // HTTP/1.1 keeps the connection open unless the client says otherwise.
        val connection = headers["connection"]?.lowercase()
        val keepAlive = connection != "close"

        val q = target.indexOf('?')
        val path = if (q < 0) target else target.substring(0, q)
        val query = if (q < 0) emptyMap() else parseQuery(target.substring(q + 1))

        return Request(method, decodePath(path), query, headers, body, keepAlive, remote)
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder(128)
        while (true) {
            val c = input.read()
            if (c == -1) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) {
                if (sb.isNotEmpty() && sb.last() == '\r') sb.setLength(sb.length - 1)
                return sb.toString()
            }
            sb.append(c.toChar())
            if (sb.length > MAX_HEADER_BYTES) throw HttpError(431, "Header line too long")
        }
    }

    private fun readFully(input: InputStream, buf: ByteArray) {
        var read = 0
        while (read < buf.size) {
            val n = input.read(buf, read, buf.size - read)
            if (n < 0) throw HttpError(400, "Truncated body")
            read += n
        }
    }

    fun write(out: BufferedOutputStream, response: Response, headOnly: Boolean) {
        val sb = StringBuilder(256)
        sb.append("HTTP/1.1 ").append(response.status).append(' ')
            .append(statusText(response.status)).append("\r\n")
        sb.append("Content-Type: ").append(response.contentType).append("\r\n")
        sb.append("Content-Length: ").append(response.body.size).append("\r\n")
        sb.append("Date: ").append(httpDate()).append("\r\n")
        for ((k, v) in response.headers) sb.append(k).append(": ").append(v).append("\r\n")
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) out.write(response.body)
    }

    private fun parseQuery(raw: String): Map<String, String> {
        if (raw.isEmpty()) return emptyMap()
        val out = HashMap<String, String>()
        for (pair in raw.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val key = if (eq < 0) pair else pair.substring(0, eq)
            val value = if (eq < 0) "" else pair.substring(eq + 1)
            out[formDecode(key)] = formDecode(value)
        }
        return out
    }

    /** Query values are form-encoded, so "+" is a space. */
    private fun formDecode(s: String): String =
        try {
            URLDecoder.decode(s, "UTF-8")
        } catch (expected: Exception) {
            s
        }

    /** In a path "+" is a literal plus and not a space. */
    fun decodePath(s: String): String =
        try {
            URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
        } catch (expected: Exception) {
            s
        }

    /** [s] as a JSON string. */
    fun quote(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private fun statusText(code: Int): String = when (code) {
        200 -> "OK"
        204 -> "No Content"
        206 -> "Partial Content"
        304 -> "Not Modified"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        409 -> "Conflict"
        413 -> "Payload Too Large"
        431 -> "Request Header Fields Too Large"
        500 -> "Internal Server Error"
        502 -> "Bad Gateway"
        503 -> "Service Unavailable"
        504 -> "Gateway Timeout"
        else -> "Status $code"
    }
}
