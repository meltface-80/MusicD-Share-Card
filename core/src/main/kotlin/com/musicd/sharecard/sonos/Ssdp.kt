package com.musicd.sharecard.sonos

import com.musicd.sharecard.Log
import com.musicd.sharecard.library.atOnce
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI

/**
 * Finds players by multicast.
 *
 * One Sonos player is enough, since it describes the whole household. The probe
 * is sent from every interface on its own socket: a single wildcard socket
 * follows the default route, which on Android is often not the network the
 * speakers are on. [SonosScan] is the fallback where multicast is filtered.
 */
object Ssdp {

    private const val TAG = "Ssdp"
    const val ADDRESS = "239.255.255.250"
    const val PORT = 1900

    /** What a sweep saw. */
    data class Result(
        val hosts: List<String>,
        /** One line per interface tried, and what it managed. */
        val notes: List<String>,
        /**
         * The full LOCATION URLs. A DLNA renderer may publish its description on
         * any port and path, and only this header says where.
         */
        val locations: List<String> = emptyList()
    )

    fun discover(
        searchTarget: String = Sonos.ZONE_PLAYER_ST,
        mx: Int = 2,
        attempts: Int = 2,
        timeoutMs: Int = 3000
    ): List<String> = sweep(searchTarget, mx, attempts, timeoutMs).hosts

    /** The full description-document URLs, which a DLNA renderer needs. */
    fun discoverLocations(
        searchTarget: String,
        timeoutMs: Int = 3000
    ): List<String> = sweep(searchTarget, timeoutMs = timeoutMs).locations

    /** As [discover], but reporting what each interface did. */
    fun sweep(
        searchTarget: String = Sonos.ZONE_PLAYER_ST,
        mx: Int = 2,
        attempts: Int = 2,
        timeoutMs: Int = 3000
    ): Result {
        val message = (
            "M-SEARCH * HTTP/1.1\r\n" +
                "HOST: $ADDRESS:$PORT\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "MX: $mx\r\n" +
                "ST: $searchTarget\r\n" +
                "\r\n"
            ).toByteArray(Charsets.US_ASCII)

        val found = LinkedHashSet<String>()
        val locations = LinkedHashSet<String>()
        val notes = ArrayList<String>()

        val interfaces = usableInterfaces()
        if (interfaces.isEmpty()) notes += "no usable network interface is up"

        // Side by side, so that a phone with several networks waits once. One that refuses to
        // send must not stop the others.
        val answers = atOnce(
            interfaces.map { nic -> { probe(nic, message, attempts, timeoutMs) } }, interfaces.size
        )
        for ((nic, answer) in interfaces.zip(answers)) {
            val heard = answer.getOrElse { Heard("failed (${it.message})") }
            notes += "${nic.name}: ${heard.note}, ${heard.hosts.count(found::add)} new"
            locations += heard.locations
        }

        if (found.isEmpty()) {
            Log.w(TAG, "no player answered SSDP on any interface: $notes")
        } else {
            Log.i(TAG, "SSDP found players at $found")
        }
        return Result(found.toList(), notes, locations.toList())
    }

    /** Up, not loopback, and carrying an IPv4 address, which is all Sonos speaks. */
    private fun usableInterfaces(): List<NetworkInterface> = try {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter {
                runCatching {
                    it.isUp && !it.isLoopback && it.supportsMulticast() &&
                        it.inetAddresses.asSequence().any { a -> a is Inet4Address }
                }.getOrDefault(false)
            }
            .toList()
    } catch (e: Exception) {
        Log.w(TAG, "could not list network interfaces: ${e.message}", e)
        emptyList()
    }

    /** What answered on one interface, and how the asking went. */
    private class Heard(var note: String = "") {
        val hosts = LinkedHashSet<String>()
        val locations = LinkedHashSet<String>()
    }

    private fun probe(nic: NetworkInterface, message: ByteArray, attempts: Int, timeoutMs: Int): Heard =
        Heard().also { it.note = ask(nic, message, attempts, timeoutMs, it) }

    private fun ask(
        nic: NetworkInterface,
        message: ByteArray,
        attempts: Int,
        timeoutMs: Int,
        heard: Heard
    ): String = try {
        MulticastSocket().use { socket ->
            socket.soTimeout = 300
            socket.timeToLive = 4
            // Send from this interface, not wherever the routing table would go.
            runCatching { socket.networkInterface = nic }
                .onFailure { return "cannot bind (${it.message})" }

            val group = InetSocketAddress(InetAddress.getByName(ADDRESS), PORT)
            val deadline = System.currentTimeMillis() + timeoutMs

            repeat(attempts) { attempt ->
                try {
                    socket.send(DatagramPacket(message, message.size, group))
                } catch (e: Exception) {
                    return "send failed (${e.message})"
                }
                // Listen between sends as well as after the last one.
                val slice = if (attempt + 1 < attempts) 400L else timeoutMs.toLong()
                collectUntil(socket, minOf(deadline, System.currentTimeMillis() + slice), heard)
            }
            "probed"
        }
    } catch (e: Exception) {
        "failed (${e.message})"
    }

    private fun collectUntil(socket: MulticastSocket, until: Long, heard: Heard) {
        val buffer = ByteArray(2048)
        while (System.currentTimeMillis() < until) {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(packet)
            } catch (expected: SocketTimeoutException) {
                continue
            } catch (e: Exception) {
                Log.w(TAG, "receive failed: ${e.message}")
                return
            }
            val reply = String(packet.data, 0, packet.length, Charsets.US_ASCII)
            if (!isSearchResponse(reply)) continue
            // LOCATION names the player's own address; the packet's source is
            // the fallback for a reply that omits it.
            val location = headerOf(reply, "location")
            if (!location.isNullOrBlank()) heard.locations += location.trim()
            val host = hostOfLocation(location) ?: packet.address?.hostAddress
            if (!host.isNullOrEmpty()) heard.hosts += host
        }
    }

    internal fun isSearchResponse(reply: String): Boolean =
        reply.lineSequence().firstOrNull()?.trim()?.uppercase()?.startsWith("HTTP/1.1 200") == true

    /** A header value from an SSDP reply, matched case-insensitively. */
    internal fun headerOf(reply: String, name: String): String? {
        val wanted = name.lowercase()
        for (line in reply.lineSequence()) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            if (line.substring(0, colon).trim().lowercase() == wanted) {
                return line.substring(colon + 1).trim()
            }
        }
        return null
    }

    internal fun hostOfLocation(location: String?): String? {
        if (location.isNullOrBlank()) return null
        return runCatching { URI(location).host }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
}
