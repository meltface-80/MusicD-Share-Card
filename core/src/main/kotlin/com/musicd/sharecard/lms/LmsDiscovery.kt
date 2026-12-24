package com.musicd.sharecard.lms

import com.musicd.sharecard.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/**
 * Finds a Lyrion server the way its own players do: a UDP broadcast on 3483,
 * answered with tag/value pairs.
 *
 *     ->  'e' "NAME" 00 "JSON" 00 "VERS" 00
 *     <-  'E' "NAME" 07 "attic" … "JSON" 04 "9000" …
 *
 * `JSON` carries the web port, so a server moved off 9000 is still found. A
 * broadcast is the first thing a mesh network or guest VLAN drops, which is why
 * [LmsSource] also tries addresses typed in by hand.
 *
 * The framing comes from the documentation, so [parseReply] is kept apart from
 * the socket and tested on its own.
 */
object LmsDiscovery {

    /** A server that answered, and where to talk to it. */
    data class Server(val host: String, val port: Int, val name: String = "")

    const val PORT = 3483

    /** Broadcasts, and collects every answer until the timeout. */
    fun discover(timeoutMs: Int = 1200): List<Server> {
        val found = LinkedHashMap<String, Server>()
        val deadline = System.currentTimeMillis() + timeoutMs
        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = timeoutMs
                val request = request()
                socket.send(
                    DatagramPacket(
                        request, request.size,
                        InetSocketAddress(InetAddress.getByName("255.255.255.255"), PORT)
                    )
                )
                val buffer = ByteArray(1500)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val host = packet.address?.hostAddress ?: continue
                    val fields = parseReply(packet.data.copyOf(packet.length))
                    if (fields.isEmpty()) continue
                    found[host] = Server(
                        host = host,
                        port = fields["JSON"]?.toIntOrNull() ?: LmsClient.DEFAULT_PORT,
                        name = fields["NAME"].orEmpty()
                    )
                }
            }
        } catch (expected: SocketTimeoutException) {
            // Everything that is going to answer has.
        } catch (e: Throwable) {
            // No network, or a VPN that refuses broadcast: not worth failing over.
            Log.w(TAG, "broadcast failed: ${e.message}")
        }
        return found.values.toList()
    }

    /** `'e'` and the tags wanted, each with a zero length. */
    internal fun request(): ByteArray {
        val out = ArrayList<Byte>()
        out += 'e'.code.toByte()
        for (tag in WANTED) {
            for (c in tag) out += c.code.toByte()
            out += 0
        }
        return out.toByteArray()
    }

    /**
     * The tag/value pairs of a reply, or empty if it is not one. A length that
     * runs off the end stops the walk and keeps what was read.
     */
    internal fun parseReply(packet: ByteArray): Map<String, String> {
        if (packet.isEmpty() || packet[0] != 'E'.code.toByte()) return emptyMap()
        val fields = LinkedHashMap<String, String>()
        var i = 1
        while (i + TAG_LENGTH < packet.size) {
            val tag = String(packet, i, TAG_LENGTH, Charsets.US_ASCII)
            i += TAG_LENGTH
            val length = packet[i].toInt() and 0xFF
            i += 1
            if (i + length > packet.size) break
            fields[tag] = String(packet, i, length, Charsets.US_ASCII).trim()
            i += length
        }
        return fields
    }

    private const val TAG = "Lms"
    private const val TAG_LENGTH = 4

    /** NAME for the diagnostics, JSON for the port, VERS to prove it is Lyrion. */
    private val WANTED = listOf("NAME", "JSON", "VERS")
}
