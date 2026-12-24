package com.musicd.sharecard.upnp

import com.musicd.sharecard.sonos.Xml
import org.w3c.dom.Element

/**
 * What a renderer says it could be asked to queue. For the diagnostics page only:
 * this app does not queue over UPnP.
 *
 * Base UPnP has no queue. AVTransport holds one URI and one "next" slot, so
 * sending to it replaces what is playing. Every real queue is a vendor's own
 * service, and only the device's documents say which one it has.
 */
internal object QueueServices {

    /** Enough to see the shape of a service. */
    private const val MAX_ACTIONS = 40
    private const val MAX_SIGNATURES = 8

    /** Is this a service that holds a real queue? Keep it in step with [describe]. */
    fun isQueue(type: String): Boolean =
        isOpenHome(type) || isSonos(type) || isLinkPlay(type)

    private fun isOpenHome(type: String) =
        type.contains("av-openhome-org", true) && type.contains("Playlist", true)

    private fun isSonos(type: String) = type.contains("sonos", true) && type.contains("Queue", true)

    private fun isLinkPlay(type: String) =
        type.contains("wiimu", true) || type.contains("PlayQueue", true)

    /** What the services advertise, which is not a promise that it works. */
    fun describe(types: List<String>): String {
        val found = ArrayList<String>()
        if (types.any(::isOpenHome)) {
            found += "OpenHome Playlist (a real queue: Insert/DeleteId/ReadList)"
        }
        if (types.any(::isSonos)) found += "Sonos Queue (AddURIToQueue)"
        if (types.any(::isLinkPlay)) found += "LinkPlay PlayQueue"
        return when {
            found.isNotEmpty() -> found.joinToString("; ")
            types.any { it.contains("AVTransport", true) } ->
                "nothing. AVTransport alone holds ONE uri and one next slot, " +
                    "so sending to it replaces what is playing"
            else -> "nothing, and it lists no AVTransport either"
        }
    }

    /**
     * `urn:av-openhome-org:service:Playlist:1` as `openhome/Playlist`. Anything that
     * is not a service URN is returned as it came.
     */
    fun shortName(urn: String): String {
        val parts = urn.split(':')
        if (parts.size < 4) return urn
        val vendor = parts[1]
            .removePrefix("schemas-").removePrefix("av-")
            .removeSuffix("-org").removeSuffix("-com")
        val name = parts.getOrNull(parts.indexOf("service") + 1) ?: return urn
        return "$vendor/$name"
    }

    /** Every action in a service's own description (its SCPD), by name. */
    fun actions(scpd: String): List<String> =
        actionNodes(scpd).mapNotNull(::nameOf).take(MAX_ACTIONS).toList()

    /** `AppendQueue(in QueueContext)`, for each action that could add a record. */
    fun signatures(scpd: String): List<String> =
        actionNodes(scpd).mapNotNull { node ->
            val name = nameOf(node)?.takeIf(::worthSigning) ?: return@mapNotNull null
            val arguments = Xml.descendants(node)
                .filter { Xml.localName(it) == "argument" }
                .mapNotNull(::argument)
            "$name(" + arguments.joinToString(", ") + ")"
        }.take(MAX_SIGNATURES).toList()

    /**
     * Actions that add a record or find one to add. A rule and not a list, because
     * the next box will name them differently.
     */
    fun worthSigning(action: String): Boolean =
        listOf("append", "insert", "add", "search", "browse", "online")
            .any { action.contains(it, ignoreCase = true) }

    private fun argument(node: Element): String? {
        val name = nameOf(node) ?: return null
        val direction = Xml.childText(node, "direction").orEmpty()
        return if (direction.isEmpty()) name else "$direction $name"
    }

    private fun actionNodes(scpd: String): Sequence<Element> {
        val root = Xml.parse(scpd) ?: return emptySequence()
        return Xml.descendants(root).filter { Xml.localName(it) == "action" }
    }

    private fun nameOf(node: Element): String? = Xml.childText(node, "name")?.ifEmpty { null }
}
