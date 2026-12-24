package com.musicd.sharecard

import com.musicd.sharecard.upnp.Description
import com.musicd.sharecard.upnp.QueueServices
import com.musicd.sharecard.upnp.Renderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a renderer says it can do, read off its own description. Base UPnP has no
 * queue; each real one is a maker's own extension: OpenHome (Linn, Volumio,
 * BubbleUPnP), Sonos or LinkPlay (WiiM).
 */
class UpnpServicesTest {

    private fun describe(services: String, name: String = "A Box"): Renderer? =
        Description.parse(
            """
            <root><device>
              <friendlyName>$name</friendlyName>
              <UDN>uuid:abc-123</UDN>
              <manufacturer>Somebody</manufacturer>
              <serviceList>$services</serviceList>
            </device></root>
            """.trimIndent(),
            "http://192.168.0.236:49152/description.xml"
        )?.renderer

    private fun service(type: String, control: String = "/ctrl", scpd: String = "/scpd.xml") =
        "<service><serviceType>$type</serviceType>" +
            "<SCPDURL>$scpd</SCPDURL><controlURL>$control</controlURL></service>"

    private val avTransport = "urn:schemas-upnp-org:service:AVTransport:1"

    // -------------------------------------------------------- every service

    @Test
    fun `every service the description lists is carried, not only AVTransport`() {
        val r = describe(
            service("urn:schemas-upnp-org:service:RenderingControl:1", "/rc") +
                service(avTransport, "/avt") +
                service("urn:av-openhome-org:service:Playlist:1", "/pl")
        )
        assertEquals(
            listOf(
                "urn:schemas-upnp-org:service:RenderingControl:1",
                avTransport,
                "urn:av-openhome-org:service:Playlist:1"
            ),
            r?.services?.map { it.type }
        )
    }

    @Test
    fun `a service listed after AVTransport is still reported`() {
        // OpenHome's Playlist is commonly listed last.
        val r = describe(service(avTransport, "/avt") + service("urn:av-openhome-org:service:Playlist:1"))
        assertTrue(
            "a queue service listed after AVTransport was dropped",
            r!!.services.any { it.type.contains("Playlist") }
        )
    }

    @Test
    fun `the AVTransport control URL is still the first one, and still resolved`() {
        val r = describe(
            service("urn:schemas-upnp-org:service:ConnectionManager:1", "/cm") +
                service(avTransport, "/upnp/control/rendertransport1")
        )
        assertEquals("http://192.168.0.236:49152/upnp/control/rendertransport1", r?.controlUrl)
    }

    @Test
    fun `a description with no AVTransport is still no renderer`() {
        assertEquals(null, describe(service("urn:av-openhome-org:service:Playlist:1")))
    }

    // ------------------------------------------------------- short names

    @Test
    fun `a service URN is shortened to vendor and name`() {
        assertEquals("upnp/AVTransport", QueueServices.shortName(avTransport))
        assertEquals("openhome/Playlist", QueueServices.shortName("urn:av-openhome-org:service:Playlist:1"))
        assertEquals("sonos/Queue", QueueServices.shortName("urn:schemas-sonos-com:service:Queue:1"))
        assertEquals("wiimu/PlayQueue", QueueServices.shortName("urn:schemas-wiimu-com:service:PlayQueue:1"))
    }

    @Test
    fun `anything that is not a service URN is printed as it arrived`() {
        assertEquals("nonsense", QueueServices.shortName("nonsense"))
        assertEquals("urn:x:y", QueueServices.shortName("urn:x:y"))
    }

    // --------------------------------------------------- what it can be asked

    @Test
    fun `AVTransport ALONE is reported as no queue, and says what it does instead`() {
        // AVTransport holds one address, so sending to it stops what is playing.
        val verdict = QueueServices.describe(listOf(avTransport))
        assertTrue(verdict, verdict.startsWith("nothing"))
        assertTrue("it must say what AVTransport does instead", verdict.contains("replaces"))
    }

    @Test
    fun `OpenHome Playlist is named as a real queue`() {
        val verdict = QueueServices.describe(
            listOf(avTransport, "urn:av-openhome-org:service:Playlist:1")
        )
        assertTrue(verdict, verdict.contains("OpenHome Playlist"))
    }

    @Test
    fun `Sonos and LinkPlay each name their own`() {
        assertTrue(
            QueueServices.describe(listOf("urn:schemas-sonos-com:service:Queue:1"))
                .contains("Sonos Queue")
        )
        assertTrue(
            QueueServices.describe(listOf("urn:schemas-wiimu-com:service:PlayQueue:1"))
                .contains("LinkPlay")
        )
    }

    @Test
    fun `a box listing nothing at all says so rather than guessing`() {
        val verdict = QueueServices.describe(emptyList())
        assertTrue(verdict, verdict.contains("no AVTransport"))
    }

    // ----------------------------------------------------- where the verbs are

    @Test
    fun `a service carries where its verbs are written down, resolved like any URL`() {
        // A service's name does not say whether it can append or only replace.
        // Its SCPD lists every action it takes.
        val r = describe(
            service(avTransport, "/avt", "/AVTransport/scpd.xml") +
                service("urn:schemas-wiimu-com:service:PlayQueue:1", "/pq", "PlayQueue1.xml")
        )
        val queue = r!!.services.last()
        assertEquals("http://192.168.0.236:49152/PlayQueue1.xml", queue.scpdUrl)
        assertEquals("http://192.168.0.236:49152/pq", queue.controlUrl)
    }

    @Test
    fun `only a service that holds a queue is asked for its verbs`() {
        // Each one asked costs a request.
        assertTrue(QueueServices.isQueue("urn:schemas-wiimu-com:service:PlayQueue:1"))
        assertTrue(QueueServices.isQueue("urn:av-openhome-org:service:Playlist:1"))
        assertTrue(QueueServices.isQueue("urn:schemas-sonos-com:service:Queue:1"))
        assertFalse(QueueServices.isQueue(avTransport))
        assertFalse(QueueServices.isQueue("urn:schemas-upnp-org:service:RenderingControl:1"))
        assertFalse(QueueServices.isQueue("urn:schemas-tencent-com:service:QPlay:1"))
    }

    @Test
    fun `every action in an SCPD is read, and nothing else is`() {
        val scpd = """
            <scpd xmlns="urn:schemas-upnp-org:service-1-0">
              <actionList>
                <action><name>CreateQueue</name>
                  <argumentList><argument><name>QueueContext</name></argument></argumentList>
                </action>
                <action><name>AppendQueue</name></action>
                <action><name>PlayQueueWithIndex</name></action>
              </actionList>
              <serviceStateTable>
                <stateVariable><name>NotAnAction</name></stateVariable>
              </serviceStateTable>
            </scpd>
        """.trimIndent()
        assertEquals(
            listOf("CreateQueue", "AppendQueue", "PlayQueueWithIndex"),
            QueueServices.actions(scpd)
        )
    }

    @Test
    fun `an SCPD that is not readable is an empty list, never a throw`() {
        assertEquals(emptyList<String>(), QueueServices.actions(""))
        assertEquals(emptyList<String>(), QueueServices.actions("not xml at all"))
        assertEquals(emptyList<String>(), QueueServices.actions("<scpd></scpd>"))
    }

    // ------------------------------------------------- and what to put in it

    /** A few of the actions a WiiM Pro Plus publishes. */
    private val playQueueScpd = """
        <scpd xmlns="urn:schemas-upnp-org:service-1-0">
          <actionList>
            <action><name>CreateQueue</name>
              <argumentList><argument>
                <name>QueueContext</name><direction>in</direction>
              </argument></argumentList>
            </action>
            <action><name>ReplaceQueue</name>
              <argumentList><argument>
                <name>QueueContext</name><direction>in</direction>
              </argument></argumentList>
            </action>
            <action><name>AppendQueue</name>
              <argumentList><argument>
                <name>QueueContext</name><direction>in</direction>
              </argument></argumentList>
            </action>
            <action><name>SearchQueueOnline</name>
              <argumentList>
                <argument><name>QueueName</name><direction>in</direction></argument>
                <argument><name>SearchKey</name><direction>in</direction></argument>
                <argument><name>Queue</name><direction>out</direction></argument>
              </argumentList>
            </action>
            <action><name>SetQueueLoopMode</name>
              <argumentList><argument>
                <name>LoopMode</name><direction>in</direction>
              </argument></argumentList>
            </action>
          </actionList>
        </scpd>
    """.trimIndent()

    @Test
    fun `the verbs that ADD a record are the ones signed`() {
        val signed = QueueServices.signatures(playQueueScpd)
        assertEquals(
            listOf(
                "AppendQueue(in QueueContext)",
                "SearchQueueOnline(in QueueName, in SearchKey, out Queue)"
            ),
            signed
        )
    }

    @Test
    fun `setting a loop mode is not one of them, and neither is replacing`() {
        // Replacing stops what is playing, so it is never offered as an answer.
        val signed = QueueServices.signatures(playQueueScpd)
        assertTrue(signed.none { it.startsWith("SetQueueLoopMode") })
        assertTrue(signed.none { it.startsWith("ReplaceQueue") })
        assertTrue(signed.none { it.startsWith("CreateQueue") })
    }

    @Test
    fun `it is a rule rather than a list, because the next box names them differently`() {
        assertTrue(QueueServices.worthSigning("AppendTracksInQueueEx"))
        assertTrue(QueueServices.worthSigning("Insert"))
        assertTrue(QueueServices.worthSigning("AddURIToQueue"))
        assertTrue(QueueServices.worthSigning("GetQueueOnline"))
        assertFalse(QueueServices.worthSigning("UserLogin"))
        assertFalse(QueueServices.worthSigning("SetRating"))
        assertFalse(QueueServices.worthSigning("TakePlayControl"))
    }

    @Test
    fun `an argument with no direction is still named`() {
        val scpd = """
            <scpd><actionList><action><name>AppendQueue</name>
              <argumentList><argument><name>QueueContext</name></argument></argumentList>
            </action></actionList></scpd>
        """.trimIndent()
        assertEquals(listOf("AppendQueue(QueueContext)"), QueueServices.signatures(scpd))
    }

    @Test
    fun `an action with no arguments at all reads as taking none`() {
        val scpd = "<scpd><actionList><action><name>BrowseQueue</name></action></actionList></scpd>"
        assertEquals(listOf("BrowseQueue()"), QueueServices.signatures(scpd))
    }
}
