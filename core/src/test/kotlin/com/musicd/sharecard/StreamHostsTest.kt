package com.musicd.sharecard

import com.musicd.sharecard.api.ArtProxy
import com.musicd.sharecard.meta.metadataHttpClient
import com.musicd.sharecard.source.StreamHosts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A music server on the LAN may serve the picture for the music it is playing.
 * Its address is neither a speaker nor public https, so the art proxy would
 * otherwise refuse it.
 */
class StreamHostsTest {

    private val hosts = StreamHosts()

    @Test
    fun `the host streaming the audio may serve the picture`() {
        hosts.remember("http://192.168.0.57:3400/stream/track/1234.flac")
        assertTrue(hosts.hosts().contains("192.168.0.57"))
    }

    @Test
    fun `a speaker's own scheme names no web host`() {
        // One Sonos following another, a TV input and a file share: none of
        // them serves pictures over http.
        hosts.remember("x-rincon:RINCON_949F3EC13E4801400")
        hosts.remember("x-sonos-htastream:RINCON_542A1B8B58A401400:spdif")
        hosts.remember("x-file-cifs://nas/music/track.flac")
        hosts.remember("")
        assertTrue(hosts.hosts().toString(), hosts.hosts().isEmpty())
    }

    @Test
    fun `it keeps the most recently played and drops the stalest`() {
        val small = StreamHosts(limit = 2)
        small.remember("http://a.example/1")
        small.remember("http://b.example/1")
        small.remember("http://c.example/1")
        assertEquals(setOf("b.example", "c.example"), small.hosts())
    }

    @Test
    fun `playing from a host again keeps it alive`() {
        val small = StreamHosts(limit = 2)
        small.remember("http://a.example/1")
        small.remember("http://b.example/1")
        small.remember("http://a.example/2")
        small.remember("http://c.example/1")
        // a was played again, so b is the stalest.
        assertEquals(setOf("a.example", "c.example"), small.hosts())
    }

    @Test
    fun `THE REPORTED CASE - the proxy allows the art once the audio is seen`() {
        val known = mutableSetOf("192.168.0.93", "192.168.0.192", "192.168.0.238")
        val proxy = ArtProxy(metadataHttpClient()) { known }
        val art = "http://192.168.0.57:3400/art/YTpDb2N0ZWF1IFR3aW5z"

        assertFalse("this is the bug", proxy.isAllowed(art))

        // The transport names .57 as the machine playing the music.
        hosts.remember("http://192.168.0.57:3400/stream/track/1234.flac")
        known += hosts.hosts()
        assertTrue("and this is the fix", proxy.isAllowed(art))
    }

    @Test
    fun `an art host that never streamed anything is still refused`() {
        val proxy = ArtProxy(metadataHttpClient()) { hosts.hosts() }
        hosts.remember("http://192.168.0.57:3400/stream/track/1234.flac")
        // One server streaming does not make another private address safe.
        assertFalse(proxy.isAllowed("http://192.168.0.99:3400/art/x"))
        assertFalse(proxy.isAllowed("http://127.0.0.1/art/x"))
        assertFalse(proxy.isAllowed("http://169.254.169.254/latest/meta-data/"))
    }
}
