package com.musicd.sharecard.sonos

import com.musicd.sharecard.Log
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Finds a Sonos player without multicast, by trying port 1400 on every address
 * of this device's own subnets.
 *
 * The last resort, for mesh systems, guest VLANs and switches that drop SSDP.
 * It never scans a range supplied from outside, which would make this app a port
 * scanner for whoever can reach it.
 */
object SonosScan {

    private const val TAG = "SonosScan"

    /** A LAN answers in single-digit milliseconds. */
    private const val CONNECT_TIMEOUT_MS = 350

    /** Covers a /24 in a few rounds without opening 254 sockets at once. */
    private const val THREADS = 48

    /** A shorter prefix than this is more addresses than a home network has. */
    private const val MIN_PREFIX = 22

    private const val MAX_HOSTS = 1024

    data class Result(val hosts: List<String>, val notes: List<String>)

    /**
     * Everything listening on port 1400. Not proof of a Sonos: the caller asks
     * each for the topology next, and anything else fails to answer that.
     */
    fun scan(timeoutMs: Long = 8000): Result {
        val notes = ArrayList<String>()
        val targets = LinkedHashSet<String>()

        for (subnet in localSubnets()) {
            val addresses = subnet.addresses()
            notes += "${subnet.describe()}: ${addresses.size} addresses"
            targets += addresses
        }
        if (targets.isEmpty()) {
            notes += "no scannable IPv4 subnet on this device"
            return Result(emptyList(), notes)
        }

        val found = java.util.Collections.synchronizedList(ArrayList<String>())
        val pool = Executors.newFixedThreadPool(THREADS) { r ->
            Thread(r, "sonos-scan").apply { isDaemon = true }
        }
        try {
            for (host in targets) {
                pool.execute {
                    if (listening(host)) {
                        found += host
                        Log.i(TAG, "something is listening on $host:${Sonos.PORT}")
                    }
                }
            }
            pool.shutdown()
            if (!pool.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS)) {
                notes += "scan hit its ${timeoutMs}ms budget before finishing"
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            notes += "scan interrupted"
        } finally {
            pool.shutdownNow()
        }

        val hosts = synchronized(found) { found.sorted() }
        notes += "found ${hosts.size} host(s) on port ${Sonos.PORT}"
        return Result(hosts, notes)
    }

    private fun listening(host: String): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, Sonos.PORT), CONNECT_TIMEOUT_MS)
            true
        }
    } catch (expected: Exception) {
        false
    }

    /** One of this device's IPv4 networks. */
    data class Subnet(val address: Inet4Address, val prefix: Short, val nic: String) {

        fun describe(): String = "$nic ${address.hostAddress}/$prefix"

        /** Every host address except our own, the network's and broadcast. */
        fun addresses(): List<String> {
            if (prefix < MIN_PREFIX || prefix > 30) return emptyList()
            val self = address.address.foldIndexed(0L) { i, acc, b ->
                acc or ((b.toLong() and 0xFF) shl ((3 - i) * 8))
            }
            val mask = (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
            val network = self and mask
            val broadcast = network or mask.inv().and(0xFFFFFFFFL)
            val count = (broadcast - network - 1)
            if (count <= 0 || count > MAX_HOSTS) return emptyList()
            val out = ArrayList<String>(count.toInt())
            var ip = network + 1
            while (ip < broadcast) {
                if (ip != self) {
                    out += "${(ip shr 24) and 0xFF}.${(ip shr 16) and 0xFF}." +
                        "${(ip shr 8) and 0xFF}.${ip and 0xFF}"
                }
                ip++
            }
            return out
        }
    }

    fun localSubnets(): List<Subnet> = try {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { nic ->
                nic.interfaceAddresses.asSequence().mapNotNull { ia ->
                    val a = ia.address
                    if (a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress) {
                        Subnet(a, ia.networkPrefixLength, nic.name)
                    } else {
                        null
                    }
                }
            }
            .toList()
    } catch (e: Exception) {
        Log.w(TAG, "could not list local subnets: ${e.message}", e)
        emptyList()
    }
}
