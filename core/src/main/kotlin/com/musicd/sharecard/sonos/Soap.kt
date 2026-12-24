package com.musicd.sharecard.sonos

import com.musicd.sharecard.Log
import com.musicd.sharecard.log.HttpTrace
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * A player answered, but not with what was asked for. [detail] is shown on the
 * diagnostics page: a UPnP 401, a timeout and an unreadable reply are three
 * different fixes.
 */
class SoapError(
    val status: Int,
    val detail: String,
    /** The UPnP error code from a SOAP Fault, when the reply carried one. */
    val upnpCode: Int? = null
) : Exception(detail)

/**
 * UPnP SOAP over HTTP.
 *
 * Follows [the UPnP-to-Sonos bridge](https://github.com/meltface-80/UPnP-to-Sonos-UPnP-bridge),
 * which works against real players. Faults are read even on an HTTP 500, which is
 * how UPnP reports a failed action, and the response wrapper is matched
 * leniently because some devices name it differently.
 */
class SoapClient(private val http: OkHttpClient = soapHttpClient()) {

    /**
     * Calls [action] on [serviceType] at [controlUrl]. Arguments are written in
     * the order given, because players reject a shuffled envelope.
     */
    fun call(
        controlUrl: String,
        serviceType: String,
        action: String,
        args: List<Pair<String, Any>> = emptyList()
    ): Map<String, String> {
        val body = buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
            append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
            append("s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">")
            append("<s:Body>")
            append("<u:").append(action).append(" xmlns:u=\"").append(serviceType).append("\">")
            for ((name, value) in args) {
                append('<').append(name).append('>')
                append(escape(value.toString()))
                append("</").append(name).append('>')
            }
            append("</u:").append(action).append('>')
            append("</s:Body></s:Envelope>")
        }

        val request = Request.Builder()
            .url(controlUrl)
            .addHeader("SOAPACTION", "\"$serviceType#$action\"")
            .addHeader("Connection", "close")
            .post(body.toRequestBody(XML_MEDIA_TYPE))
            .build()

        val text: String
        val code: Int
        try {
            http.newCall(request).execute().use { response ->
                code = response.code
                text = response.body?.string().orEmpty()
            }
        } catch (e: Exception) {
            // The exception type is kept: a timeout and a refused connection
            // point at different problems.
            throw SoapError(
                0,
                "$action: no reply (${e.javaClass.simpleName}: ${e.message})"
            )
        }

        val root = Xml.parse(text)
            ?: throw SoapError(code, "$action: HTTP $code, reply was not XML — ${snippet(text)}")

        // Before the status code is judged, or a 500 would hide the UPnP error
        // that says what went wrong.
        faultOf(root)?.let { throw it.withAction(action) }

        if (code != 200) {
            throw SoapError(code, "$action: HTTP $code — ${snippet(text)}")
        }

        val body_ = Xml.find(root, "Body")
            ?: throw SoapError(code, "$action: no SOAP Body in the reply — ${snippet(text)}")

        val wrapper = Xml.children(body_).firstOrNull {
            val name = Xml.localName(it)
            name == "${action}Response" || name == action
        // Some devices use an unexpected wrapper name around a usable reply.
        } ?: Xml.children(body_).firstOrNull()
        ?: throw SoapError(code, "$action: empty SOAP Body — ${snippet(text)}")

        val out = LinkedHashMap<String, String>()
        for (child in Xml.children(wrapper)) {
            out[Xml.localName(child)] = child.textContent.orEmpty()
        }
        Log.d(TAG, "$action -> ${out.keys}")
        return out
    }

    /** A SOAP Fault anywhere in the reply, as a [SoapError]. */
    private fun faultOf(root: org.w3c.dom.Element): SoapError? {
        val fault = Xml.find(root, "Fault") ?: return null
        var code: Int? = null
        var description = ""
        for (node in Xml.descendants(fault)) {
            val value = Xml.text(node)
            when (Xml.localName(node)) {
                "errorCode" -> code = value.trim().toIntOrNull()
                "errorDescription" -> if (value.isNotEmpty()) description = value
                // "UPnPError" is the spec's fixed literal and says nothing.
                "faultstring" ->
                    if (description.isEmpty() && value.isNotEmpty() && value != "UPnPError") {
                        description = value
                    }
            }
        }
        val named = code?.let { UPNP_ERRORS[it] }
        val text = listOfNotNull(
            code?.let { "UPnP $it" },
            named,
            description.takeIf { it.isNotEmpty() && it != named }
        ).joinToString(" — ").ifEmpty { "SOAP Fault with no error code" }
        return SoapError(500, text, code)
    }

    private fun SoapError.withAction(action: String) =
        SoapError(status, "$action: $detail", upnpCode)

    /** Enough of a reply to recognise it. */
    private fun snippet(text: String): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        return if (flat.length <= 160) flat else flat.take(160) + "…"
    }

    private fun escape(s: String): String = buildString(s.length) {
        for (c in s) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> append(c)
        }
    }

    private companion object {
        const val TAG = "Soap"
        val XML_MEDIA_TYPE = "text/xml; charset=\"utf-8\"".toMediaType()

        /** The UPnP codes worth naming. */
        val UPNP_ERRORS = mapOf(
            401 to "Invalid Action",
            402 to "Invalid Args",
            412 to "Not authorised",
            501 to "Action Failed",
            600 to "Argument Value Invalid",
            701 to "Transition not available",
            702 to "No contents",
            705 to "Transport is locked",
            718 to "Invalid InstanceID"
        )
    }
}

/**
 * okhttp for devices on the LAN. Ten seconds to read, because the topology of a
 * real household is a large document and a busy player is slow to produce it.
 */
fun soapHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(4, TimeUnit.SECONDS)
    .readTimeout(10, TimeUnit.SECONDS)
    .callTimeout(12, TimeUnit.SECONDS)
    .retryOnConnectionFailure(false)
    .addInterceptor(HttpTrace("Players"))
    .build()
