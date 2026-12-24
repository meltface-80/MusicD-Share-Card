package com.musicd.sharecard.roon

import com.musicd.sharecard.Log
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.UUID

/**
 * Finds a Roon Core, with Roon's own discovery protocol over UDP.
 *
 * A query goes to 239.255.90.90:9003, and as a broadcast because home Wi-Fi often drops
 * multicast. Every Core answers with its `unique_id` and the port of its API.
 *
 * Packet layout, from `sood.js` in node-roon-api:
 *
 *     "SOOD" | 0x02 | 'Q' or 'R' | property*
 *     property := name_len:u8 | name | value_len:u16be | value
 *
 * A value length of 0xFFFF means null.
 */
object Sood {

    private const val TAG = "Sood"
    const val PORT = 9003
    const val MULTICAST_IP = "239.255.90.90"

    /** The service id every Roon Core answers to. */
    private const val ROON_SERVICE_ID = "00720724-5143-4a9b-abac-0e50cba674bb"

    data class Found(
        val host: String,
        val port: Int,
        val uniqueId: String,
        val displayName: String?
    )

    private fun writeProp(out: ByteArrayOutputStream, name: String, value: String) {
        val n = name.toByteArray(Charsets.UTF_8)
        out.write(n.size and 0xFF)
        out.write(n)
        val v = value.toByteArray(Charsets.UTF_8)
        out.write((v.size shr 8) and 0xFF)
        out.write(v.size and 0xFF)
        out.write(v)
    }

    fun buildQuery(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("SOOD".toByteArray(Charsets.UTF_8))
        out.write(2)
        out.write('Q'.code)
        writeProp(out, "_tid", UUID.randomUUID().toString())
        writeProp(out, "query_service_id", ROON_SERVICE_ID)
        return out.toByteArray()
    }

    /** The properties in a reply, or null if this is not one. */
    fun parseReply(buf: ByteArray, length: Int): Map<String, String?>? {
        if (length < 6) return null
        if (String(buf, 0, 4, Charsets.UTF_8) != "SOOD") return null
        if (buf[4].toInt() != 2) return null
        if (buf[5].toInt().toChar() != 'R') return null

        val props = HashMap<String, String?>()
        var pos = 6
        while (pos < length) {
            val nameLen = buf[pos++].toInt() and 0xFF
            if (nameLen == 0 || pos + nameLen > length) return null
            val name = String(buf, pos, nameLen, Charsets.UTF_8)
            pos += nameLen
            if (pos + 2 > length) return null
            val valLen = ((buf[pos++].toInt() and 0xFF) shl 8) or (buf[pos++].toInt() and 0xFF)
            when {
                valLen == 0xFFFF -> props[name] = null
                valLen == 0 -> props[name] = ""
                pos + valLen > length -> return null
                else -> {
                    props[name] = String(buf, pos, valLen, Charsets.UTF_8)
                    pos += valLen
                }
            }
        }
        return props
    }

    /**
     * Blocks for [timeoutMs] and reports every Core that answers. The query is repeated,
     * because the first one is easily lost. On Android the caller must hold a multicast
     * lock, or no reply arrives.
     */
    fun discover(timeoutMs: Long, onFound: (Found) -> Unit) {
        val socket = MulticastSocket()
        try {
            socket.timeToLive = 32
            socket.broadcast = true
            socket.soTimeout = 400

            val query = buildQuery()
            val targets = ArrayList<InetAddress>()
            targets += InetAddress.getByName(MULTICAST_IP)
            targets += InetAddress.getByName("255.255.255.255")
            targets += subnetBroadcasts()

            val deadline = System.currentTimeMillis() + timeoutMs
            var nextSend = 0L
            val seen = HashSet<String>()
            val buf = ByteArray(2048)

            while (System.currentTimeMillis() < deadline) {
                val now = System.currentTimeMillis()
                if (now >= nextSend) {
                    for (target in targets) send(socket, query, target)
                    nextSend = now + 1500
                }
                val found = receive(socket, buf) ?: continue
                if (!seen.add(found.uniqueId)) continue

                Log.i(TAG, "found core ${found.uniqueId} at ${found.host}:${found.port}")
                onFound(found)
            }
        } finally {
            socket.close()
        }
    }

    private fun send(socket: MulticastSocket, query: ByteArray, target: InetAddress) {
        try {
            socket.send(DatagramPacket(query, query.size, target, PORT))
        } catch (e: Exception) {
            Log.d(TAG, "send to $target failed: ${e.message}")
        }
    }

    /** The next answer, or null when none came in time or it was not from a Core. */
    private fun receive(socket: MulticastSocket, buf: ByteArray): Found? {
        val packet = DatagramPacket(buf, buf.size)
        try {
            socket.receive(packet)
        } catch (expected: SocketTimeoutException) {
            return null
        }
        val props = parseReply(packet.data, packet.length).orEmpty()
        val uniqueId = props["unique_id"]
        val port = props["http_port"]?.toIntOrNull()
        val host = props["_replyaddr"] ?: packet.address.hostAddress
        return if (uniqueId == null || port == null || host == null) null
        else Found(host, port, uniqueId, props["name"] ?: props["display_name"])
    }

    private fun subnetBroadcasts(): List<InetAddress> {
        val out = ArrayList<InetAddress>()
        try {
            NetworkInterface.getNetworkInterfaces().asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.interfaceAddresses }
                .mapNotNullTo(out) { it.broadcast }
        } catch (e: Exception) {
            Log.d(TAG, "enumerating interfaces failed: ${e.message}")
        }
        return out
    }
}
