package com.musicd.sharecard.source

import java.net.URI
import java.util.Collections

/**
 * Machines seen sending audio to a speaker in this house, which may therefore
 * also serve that music's cover.
 *
 * A music server on the LAN puts an art URL on its own address into the metadata,
 * and the art proxy refuses LAN addresses it does not know. The host is taken
 * from the transport URI only, never from the art URL, which is the part an
 * attacker could choose, and never because an address looks local.
 */
class StreamHosts(private val limit: Int = LIMIT) {

    /** In order and capped. Synchronised: cards write while art requests read. */
    private val hosts = Collections.synchronizedSet(LinkedHashSet<String>())

    /**
     * Notes the host of an http(s) transport URI. Sonos's own schemes name a
     * speaker, a TV input or a share, which serve no pictures.
     */
    fun remember(uri: String) {
        val trimmed = uri.trim()
        if (!trimmed.startsWith("http://", true) && !trimmed.startsWith("https://", true)) return
        val host = runCatching { URI(trimmed).host }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return
        synchronized(hosts) {
            // Re-inserted at the end, so the cap drops the longest unplayed.
            hosts.remove(host)
            hosts += host
            while (hosts.size > limit) {
                val oldest = hosts.first()
                hosts.remove(oldest)
            }
        }
    }

    fun hosts(): Set<String> = synchronized(hosts) { LinkedHashSet(hosts) }

    private companion object {
        /** Enough for a household's servers and a few stations. */
        const val LIMIT = 8
    }
}
