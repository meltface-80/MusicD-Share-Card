package com.musicd.sharecard

import com.musicd.sharecard.lms.LmsClient
import com.musicd.sharecard.lms.LmsDiscovery
import com.musicd.sharecard.lms.LmsSource
import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.sonos.Household
import com.musicd.sharecard.sonos.SoapClient
import com.musicd.sharecard.sonos.SonosScan
import com.musicd.sharecard.sonos.SonosSource
import com.musicd.sharecard.source.KnownAddresses
import com.musicd.sharecard.upnp.UpnpSource
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A device found once is asked at its old address after a restart, before anything is searched. */
class KnownDevicesTest {

    /** What is on the disk. */
    private class Shelf : CacheStore {
        val held = HashMap<String, String>()
        override fun load(namespace: String) = held.toMap()
        override fun put(namespace: String, key: String, value: String) {
            held[key] = value
        }
        override fun remove(namespace: String, key: String) {}
    }

    private val shelf = Shelf()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody(
                if (request.path == "/jsonrpc.js") PLAYERS else DESCRIPTION
            )
        }
        start()
    }
    private var searches = 0

    @After
    fun stop() = server.shutdown()

    private fun <T> searched(found: List<T>): List<T> {
        searches++
        return found
    }

    private fun upnp(found: List<String>) = UpnpSource(
        SoapClient(OkHttpClient()), OkHttpClient(), KnownAddresses(shelf, "UPnP"), discover = { searched(found) }
    )

    private val address = server.url("/description.xml").toString()

    @Test
    fun `a renderer is there again before anything is searched`() {
        upnp(listOf(address)).look()
        assertEquals(1, searches)

        val restarted = upnp(emptyList())
        restarted.askKnown()
        assertEquals(listOf("WiiM Pro Plus"), restarted.zones().map { it.name })
        assertEquals("nothing was searched for", 1, searches)
    }

    @Test
    fun `a search that misses a renderer does not lose it`() {
        upnp(listOf(address)).look()
        val restarted = upnp(emptyList())
        restarted.look()
        assertEquals(1, restarted.zones().size)
    }

    @Test
    fun `a renderer that has gone is not listed, and is remembered for when it is back`() {
        shelf.held["UPnP"] = "http://127.0.0.1:1/gone.xml"
        val source = upnp(emptyList())
        source.look()
        assertEquals(0, source.zones().size)
        assertEquals("http://127.0.0.1:1/gone.xml", shelf.held["UPnP"])
    }

    @Test
    fun `a Sonos household is read from an address found before the restart`() {
        fun household(found: List<String>) = Household(
            playerAt = { FakePlayer(it, topology = TOPOLOGY) },
            known = KnownAddresses(shelf, "Sonos"),
            discover = { searched(found) },
            scan = { SonosScan.Result(emptyList(), emptyList()) }
        )
        household(listOf("10.0.0.1")).look()
        assertEquals(1, searches)

        val restarted = SonosSource(household(emptyList()))
        restarted.look()
        assertEquals(listOf("Living Room"), restarted.zones().map { it.name })
        assertEquals("one player describes them all", 1, searches)
    }

    @Test
    fun `a Lyrion server is asked at the address it had`() {
        fun lyrion(found: List<LmsDiscovery.Server>) = LmsSource(
            LmsClient(OkHttpClient()), discover = { searched(found) }, known = KnownAddresses(shelf, "Lyrion")
        )
        lyrion(listOf(LmsDiscovery.Server(server.hostName, server.port))).look()

        val restarted = lyrion(emptyList())
        restarted.askKnown()
        assertEquals(listOf("Kitchen"), restarted.zones().map { it.name })
        assertEquals(1, searches)
    }

    @Test
    fun `a disk that fails costs a search and nothing else`() {
        val broken = object : CacheStore {
            override fun load(namespace: String): Map<String, String> = throw NoClassDefFoundError("x")
            override fun put(namespace: String, key: String, value: String): Unit = error("full")
            override fun remove(namespace: String, key: String) {}
        }
        val source = UpnpSource(
            SoapClient(OkHttpClient()), OkHttpClient(), KnownAddresses(broken, "UPnP"), discover = { listOf(address) }
        )
        source.look()
        assertTrue(source.zones().isNotEmpty())
    }

    private companion object {
        const val DESCRIPTION = """<?xml version="1.0"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0"><device>
              <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
              <friendlyName>WiiM Pro Plus</friendlyName><manufacturer>Linkplay</manufacturer>
              <UDN>uuid:FF98FCDE</UDN>
              <serviceList><service>
                <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                <controlURL>/upnp/control/rendertransport1</controlURL>
              </service></serviceList>
            </device></root>"""

        const val PLAYERS =
            """{"result":{"players_loop":[{"playerid":"00:04:20:aa:bb:cc","name":"Kitchen","connected":1}]}}"""

        const val TOPOLOGY = """<ZoneGroupState><ZoneGroups>
              <ZoneGroup Coordinator="RINCON_A" ID="g1">
                <ZoneGroupMember UUID="RINCON_A" ZoneName="Living Room" Location="http://10.0.0.1:1400/x"/>
              </ZoneGroup></ZoneGroups></ZoneGroupState>"""
    }
}
