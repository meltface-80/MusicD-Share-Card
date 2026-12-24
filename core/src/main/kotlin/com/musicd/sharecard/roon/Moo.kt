package com.musicd.sharecard.roon

import java.io.ByteArrayOutputStream

/**
 * Roon's message format. Each WebSocket frame carries one message, much like HTTP, with
 * LF line endings:
 *
 *     MOO/1 REQUEST com.roonlabs.transport:2/change_volume
 *     Request-Id: 7
 *     Content-Length: 63
 *     Content-Type: application/json
 *
 *     {"output_id":"1701...","how":"relative_step","value":1}
 *
 * REQUEST goes either way, COMPLETE is the last answer to one, and CONTINUE is an answer
 * with more to come, which is how subscriptions send updates. Request-Id ties an answer
 * to its request.
 */
object Moo {

    const val VERB_REQUEST = "REQUEST"
    const val VERB_COMPLETE = "COMPLETE"
    const val VERB_CONTINUE = "CONTINUE"

    class Message(
        val verb: String,
        /** Only set for REQUEST, e.g. "com.roonlabs.ping:1". */
        val service: String?,
        /** The method of a REQUEST, or the result ("Success", "Changed", ...). */
        val name: String,
        val requestId: String,
        val headers: Map<String, String>,
        val body: ByteArray?
    ) {
        val bodyText: String? get() = body?.toString(Charsets.UTF_8)
    }

    /** [line] is "service/method" for a request, or the name of the result. */
    fun encode(
        verb: String,
        line: String,
        requestId: Int,
        body: ByteArray? = null,
        contentType: String? = "application/json"
    ): ByteArray {
        val header = StringBuilder()
        header.append("MOO/1 ").append(verb).append(' ').append(line).append('\n')
        header.append("Request-Id: ").append(requestId).append('\n')
        if (body != null) {
            header.append("Content-Length: ").append(body.size).append('\n')
            header.append("Content-Type: ").append(contentType ?: "application/json").append('\n')
        }
        header.append('\n')

        val out = ByteArrayOutputStream()
        out.write(header.toString().toByteArray(Charsets.UTF_8))
        if (body != null) out.write(body)
        return out.toByteArray()
    }

    /** Null for anything that is not one whole message. */
    fun parse(buf: ByteArray): Message? {
        val (lines, bodyStart) = head(buf) ?: return null
        val first = firstLine(lines.first()) ?: return null

        val headers = HashMap<String, String>()
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon < 0) return null
            headers[line.substring(0, colon)] = line.substring(colon + 1).trimStart()
        }
        val requestId = headers.remove("Request-Id") ?: return null
        val length = headers.remove("Content-Length")?.toIntOrNull() ?: 0
        if (length > buf.size - bodyStart) return null
        val body = if (length > 0) buf.copyOfRange(bodyStart, bodyStart + length) else null
        return Message(first.verb, first.service, first.name, requestId, headers, body)
    }

    /** The lines above the blank one, and where the body starts. Null without a blank line. */
    private fun head(buf: ByteArray): Pair<List<String>, Int>? {
        val lines = ArrayList<String>()
        var start = 0
        for (i in buf.indices) {
            if (buf[i] != LINE_FEED) continue
            if (i == start && lines.isNotEmpty()) return lines to i + 1
            lines += String(buf, start, i - start, Charsets.UTF_8)
            start = i + 1
        }
        return null
    }

    private class FirstLine(val verb: String, val service: String?, val name: String)

    /** `MOO/1 <VERB> <rest>`, where the rest of a request is `<service>/<name>`. */
    private fun firstLine(line: String): FirstLine? {
        val words = line.split(' ', limit = 3)
        if (!line.startsWith("MOO/") || words.size < 3) return null
        val (_, verb, rest) = words
        if (verb != VERB_REQUEST) return FirstLine(verb, null, rest)
        val slash = rest.indexOf('/')
        return if (slash < 0) null
        else FirstLine(verb, rest.substring(0, slash), rest.substring(slash + 1))
    }

    private const val LINE_FEED: Byte = 0x0A
}
