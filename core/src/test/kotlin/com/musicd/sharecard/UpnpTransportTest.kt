package com.musicd.sharecard

import com.musicd.sharecard.sonos.SoapClient
import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.upnp.UpnpSource
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a DLNA renderer is playing. `GetPositionInfo` describes the track and
 * `GetMediaInfo` the transport as a whole, and some renderers fill in only the
 * second.
 *
 * Driven through a real HTTP server, so the SOAP this app builds is exercised
 * too. The device's side of it is written from the documentation.
 */
class UpnpTransportTest {

    private val server = MockWebServer()

    /** Which AVTransport actions the app sent. */
    private val asked = mutableListOf<String>()

    private var state = "PLAYING"
    private var trackMeta = ""
    private var mediaMeta = ""
    private var mediaUri = ""

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path.orEmpty().contains("description")) {
                    return MockResponse().setBody(description)
                        .setHeader("Content-Type", "text/xml")
                }
                val action = request.getHeader("SOAPACTION").orEmpty()
                    .substringAfterLast('#').trim('"')
                asked += action
                val fields = when (action) {
                    "GetTransportInfo" -> mapOf("CurrentTransportState" to state)
                    "GetPositionInfo" -> mapOf("Track" to "1", "TrackMetaData" to trackMeta)
                    "GetMediaInfo" -> mapOf(
                        "CurrentURI" to mediaUri,
                        "CurrentURIMetaData" to mediaMeta
                    )
                    else -> emptyMap()
                }
                return MockResponse().setBody(envelope(action, fields))
                    .setHeader("Content-Type", "text/xml")
            }
        }
        server.start()
    }

    @After
    fun stop() = server.shutdown()

    private val description: String
        get() = """
            <root><device>
              <friendlyName>WiiM Pro Plus</friendlyName>
              <UDN>uuid:wiim-1</UDN>
              <manufacturer>Linkplay</manufacturer>
              <serviceList>
                <service>
                  <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                  <SCPDURL>/AVTransport.xml</SCPDURL>
                  <controlURL>/upnp/control/AVTransport1</controlURL>
                </service>
              </serviceList>
            </device></root>
        """.trimIndent()

    private fun envelope(action: String, fields: Map<String, String>): String = buildString {
        append("<?xml version=\"1.0\"?>")
        append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body>")
        append("<u:").append(action).append("Response xmlns:u=\"")
        append("urn:schemas-upnp-org:service:AVTransport:1\">")
        for ((name, value) in fields) {
            append('<').append(name).append('>')
            append(value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"))
            append("</").append(name).append('>')
        }
        append("</u:").append(action).append("Response></s:Body></s:Envelope>")
    }

    private fun didl(title: String, artist: String, album: String, art: String = ""): String =
        """
        <DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/"
                   xmlns:dc="http://purl.org/dc/elements/1.1/"
                   xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">
          <item><dc:title>$title</dc:title>
            <upnp:artist>$artist</upnp:artist>
            <upnp:album>$album</upnp:album>
            ${if (art.isEmpty()) "" else "<upnp:albumArtURI>$art</upnp:albumArtURI>"}
          </item>
        </DIDL-Lite>
        """.trimIndent()

    private fun source() = UpnpSource(
        soap = SoapClient(OkHttpClient()),
        http = OkHttpClient(),
        discover = { listOf(server.url("/description.xml").toString()) }
    ).apply { look() }

    // ------------------------------------------------------ what is playing

    @Test
    fun `a renderer that describes the record only on its transport still makes a card`() {
        trackMeta = "NOT_IMPLEMENTED"
        mediaMeta = didl("Nightmares", "Christine and the Queens", "Redcar")
        val playing = source().nowPlaying(null)

        assertEquals("Redcar", playing?.album)
        assertEquals("Christine and the Queens", playing?.artist)
        assertEquals(PlayState.PLAYING, playing?.state)
    }

    @Test
    fun `the transport fills only the gaps the track left`() {
        trackMeta = didl("Nightmares", "", "")
        mediaMeta = didl("Redcar", "Christine and the Queens", "Redcar")
        val playing = source().nowPlaying(null)

        assertEquals("Nightmares", playing?.track)
        assertEquals("Redcar", playing?.album)
        assertEquals("Christine and the Queens", playing?.artist)
    }

    @Test
    fun `a renderer that described the record fully is not asked twice`() {
        trackMeta = didl("Nightmares", "Christine and the Queens", "Redcar")
        source().nowPlaying(null)

        assertTrue("asked: $asked", asked.contains("GetPositionInfo"))
        assertEquals("asked: $asked", 0, asked.count { it == "GetMediaInfo" })
    }

    @Test
    fun `a renderer with nothing on either reply still describes nothing`() {
        state = "STOPPED"
        trackMeta = "NOT_IMPLEMENTED"
        mediaMeta = "NOT_IMPLEMENTED"

        assertNull(source().nowPlaying(null))
    }

    @Test
    fun `a station announcing Artist - Title is the only metadata some streams send`() {
        trackMeta = """
            <DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/"
                       xmlns:r="urn:schemas-rinconnetworks-com:metadata-1-0/">
              <item><r:streamContent>Bill Callahan - Drover</r:streamContent></item>
            </DIDL-Lite>
        """.trimIndent()
        mediaMeta = "NOT_IMPLEMENTED"
        val playing = source().nowPlaying(null)

        assertEquals("Bill Callahan", playing?.artist)
        assertEquals("Drover", playing?.track)
    }

    // ------------------------------------------------------- the raw report

    @Test
    fun `the diagnostics carry both replies verbatim`() {
        // The device's own words, not this app's reading of them.
        trackMeta = "NOT_IMPLEMENTED"
        mediaMeta = didl("Nightmares", "Christine and the Queens", "Redcar")
        val lines = source().diagnostics().joinToString("\n")

        assertTrue(lines, lines.contains("GetTransportInfo"))
        assertTrue(lines, lines.contains("CurrentTransportState: PLAYING"))
        assertTrue(lines, lines.contains("TrackMetaData: NOT_IMPLEMENTED"))
        assertTrue(lines, lines.contains("Redcar"))
    }

    @Test
    fun `a long document is cut with its length stated, never silently`() {
        val long = "x".repeat(UpnpSource.MAX_RAW + 50)
        val cut = UpnpSource.snippet(long)

        assertTrue(cut, cut.endsWith("(${UpnpSource.MAX_RAW + 50} chars)"))
        assertEquals("a b c", UpnpSource.snippet("  a\n\n  b\tc  "))
    }
}
