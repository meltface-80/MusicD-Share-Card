package com.musicd.sharecard.upnp

import com.musicd.sharecard.sonos.Xml
import org.w3c.dom.Element
import java.net.URI

/** One MediaRenderer: where to talk to it, and what to call it. */
data class Renderer(
    val udn: String,
    val friendlyName: String,
    val host: String,
    val controlUrl: String,
    /** Everything its description lists. For the diagnostics page only. */
    val services: List<Service> = emptyList(),
    /** What each queue service can be asked, by [QueueServices.shortName]. */
    val queueActions: Map<String, List<String>> = emptyMap(),
    /** The arguments of the actions that would add a record to a queue. */
    val queueSignatures: Map<String, List<String>> = emptyMap()
)

/** One service: what it is, where its actions are described and where to send them. */
data class Service(
    val type: String,
    val scpdUrl: String? = null,
    val controlUrl: String? = null
)

/**
 * A device description document. A renderer names its control URLs in one, where a
 * Sonos player has them at fixed paths.
 */
internal class Description(val renderer: Renderer, val isSonos: Boolean) {

    companion object {
        /** More than this is more than is readable. */
        private const val MAX_SERVICES = 16

        /** Null when it names no AVTransport, which is what makes it a renderer. */
        fun parse(xml: String, documentUrl: String): Description? {
            val root = Xml.parse(xml) ?: return null
            fun first(name: String) = Xml.find(root, name)?.let(Xml::text).orEmpty()
            val udn = first("UDN").removePrefix("uuid:")
            val modelName = first("modelName")

            val listed = Xml.descendants(root).filter { Xml.localName(it) == "service" }.toList()
            // AVTransport's own URL, and not the first one in the document. The
            // whole list is kept, because a queue service may come after it.
            val controlUrl = listed
                .filter { typeOf(it).contains("AVTransport", ignoreCase = true) }
                .firstNotNullOfOrNull { Xml.childText(it, "controlURL")?.ifEmpty { null } }
                ?.let { resolve(documentUrl, it) } ?: return null

            val host = runCatching { URI(documentUrl).host }.getOrNull().orEmpty()
            if (host.isEmpty() || udn.isEmpty()) return null

            return Description(
                Renderer(
                    udn = udn,
                    friendlyName = first("friendlyName").ifEmpty { modelName.ifEmpty { host } },
                    host = host,
                    controlUrl = controlUrl,
                    services = listed.filter { typeOf(it).isNotEmpty() }
                        .take(MAX_SERVICES).map { serviceOf(it, documentUrl) }
                ),
                isSonos = first("manufacturer").contains("Sonos", ignoreCase = true) ||
                    modelName.contains("Sonos", ignoreCase = true)
            )
        }

        private fun typeOf(node: Element): String = Xml.childText(node, "serviceType").orEmpty()

        private fun serviceOf(node: Element, documentUrl: String): Service {
            fun url(name: String) =
                Xml.childText(node, name)?.takeIf { it.isNotEmpty() }?.let { resolve(documentUrl, it) }
            return Service(typeOf(node), scpdUrl = url("SCPDURL"), controlUrl = url("controlURL"))
        }

        /** A relative URL is relative to the document's own address. */
        private fun resolve(documentUrl: String, url: String): String? = try {
            URI(documentUrl).resolve(url).toString()
        } catch (expected: Exception) {
            null
        }
    }
}
