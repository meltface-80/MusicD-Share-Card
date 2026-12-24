package com.musicd.sharecard

import com.musicd.sharecard.lms.LmsClient
import com.musicd.sharecard.lms.LmsDiscovery
import com.musicd.sharecard.lms.LmsSource
import com.musicd.sharecard.sonos.Household
import com.musicd.sharecard.sonos.SonosScan
import com.musicd.sharecard.sonos.Transport
import com.musicd.sharecard.upnp.UpnpSource
import com.musicd.sharecard.sonos.SoapClient
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A sweep that found nothing is an answer, and is remembered like any other. If
 * it were not, every question would search the network again. Refresh still
 * looks, which is how a speaker switched on a moment ago is found.
 */
class EmptySweepTest {

    // ------------------------------------------------------------- Sonos

    @Test
    fun `a household that found nothing is not searched again until refresh`() {
        var sweeps = 0
        var scans = 0
        val household = Household(
            playerAt = { error("no player should ever be reached") },
            discover = { sweeps++; emptyList() },
            scan = { scans++; SonosScan.Result(emptyList(), emptyList()) }
        )

        household.refresh()
        household.refresh()
        household.refresh()
        assertEquals("SSDP ran once per question", 1, sweeps)
        assertEquals("the subnet scan ran once per question", 1, scans)

        household.refresh(force = true)
        assertEquals("Refresh must still look", 2, sweeps)
        assertEquals("Refresh must still look", 2, scans)
    }

    // -------------------------------------------------------------- UPnP

    @Test
    fun `a renderer search that found nothing is not repeated until refresh`() {
        var sweeps = 0
        val upnp = UpnpSource(
            soap = SoapClient(OkHttpClient()),
            http = OkHttpClient(),
            discover = { sweeps++; emptyList() }
        )

        upnp.zones()
        upnp.zones()
        upnp.nowPlaying(null)
        assertEquals("SSDP ran once per question", 1, sweeps)

        upnp.refresh()
        assertEquals("Refresh must still look", 2, sweeps)
    }

    // ------------------------------------------------------------ Lyrion

    @Test
    fun `a broadcast that found no server is not repeated until refresh`() {
        var broadcasts = 0
        val lms = LmsSource(
            client = LmsClient(OkHttpClient()),
            hosts = { emptyList() },
            discover = { broadcasts++; emptyList<LmsDiscovery.Server>() }
        )

        lms.zones()
        lms.zones()
        lms.nowPlaying(null)
        assertEquals("the broadcast went out once per question", 1, broadcasts)

        lms.refresh()
        assertEquals("Refresh must still look", 2, broadcasts)
    }
}
