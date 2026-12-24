package com.musicd.sharecard

import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Playing
import com.musicd.sharecard.source.Sources
import com.musicd.sharecard.source.ZoneRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rooms are opt-in, and a room that is switched off is not asked at all rather
 * than merely hidden. So these assert that the speaker is never reached, not
 * just that a name is missing from a list.
 */
class ZoneFilterTest {

    private fun card(zone: String, album: String, state: PlayState = PlayState.PLAYING) =
        playing("Sonos", zone, album, "Someone", state = state)

    private fun sonos(vararg rooms: Playing) =
        FakeSource("Sonos", rooms.associateBy { it.zoneName })

    // ------------------------------------------------------------ the list

    @Test
    fun `a fresh install can see every room and may answer about none`() {
        val sources = Sources(listOf(sonos(card("Kitchen", "Spiderland"))))
        sources.zoneFilter = { false }

        // The settings screen lists the room; everything else sees none.
        assertEquals(listOf("Kitchen"), sources.allZones().map { it.name })
        assertTrue(sources.zones().isEmpty())
        assertTrue(!sources.anyZones())
    }

    @Test
    fun `enabling one room lets that one through and no others`() {
        val sources = Sources(
            listOf(
                sonos(
                    card("Kitchen", "Spiderland"),
                    card("Lounge", "Loveless")
                )
            )
        )
        val kitchen = ZoneRef.idFor("Sonos", "Kitchen")
        sources.zoneFilter = { it == kitchen }

        assertEquals(listOf("Kitchen"), sources.zones().map { it.name })
        assertEquals(2, sources.allZones().size)
    }

    // ------------------------------------------- switched off is not asked

    @Test
    fun `a switched-off room is not asked, even by id`() {
        val source = sonos(card("Kitchen", "Spiderland"))
        val sources = Sources(listOf(source))
        sources.zoneFilter = { false }

        // A page left open since before it was switched off still names it.
        assertNull(sources.inZone(ZoneRef.idFor("Sonos", "Kitchen")))
        assertTrue("the speaker was reached anyway: ${source.askedFor}", source.askedFor.isEmpty())
    }

    @Test
    fun `the ladder does not answer with a switched-off room`() {
        val sources = Sources(listOf(sonos(card("Kitchen", "Spiderland"))))
        sources.zoneFilter = { false }
        assertNull(sources.nowPlaying(null))
    }

    @Test
    fun `naming a switched-off room by id does not take the fast path`() {
        // The fast path returns a chosen room outright when it is playing and
        // its answer is complete.
        val sources = Sources(listOf(sonos(card("Kitchen", "Spiderland"))))
        sources.zoneFilter = { false }
        assertNull(sources.nowPlaying(ZoneRef.idFor("Sonos", "Kitchen")))
    }

    // ------------------------------------------- an enabled room beside it

    @Test
    fun `an enabled room is found even when its source volunteers a disabled one`() {
        // Asked for no room in particular, the source volunteers the Lounge.
        // Dropping that answer must not lose the Kitchen with it.
        val sources = Sources(
            listOf(
                sonos(
                    card("Lounge", "Loveless"),
                    card("Kitchen", "Spiderland")
                )
            )
        )
        sources.zoneFilter = { it == ZoneRef.idFor("Sonos", "Kitchen") }

        val playing = sources.nowPlaying(null)
        assertNotNull("the enabled room was lost with its source", playing)
        assertEquals("Spiderland", playing?.album)
        assertEquals("Kitchen", playing?.zoneName)
    }

    @Test
    fun `the chooser grid lists enabled rooms only, silent ones included`() {
        val sources = Sources(
            listOf(
                sonos(
                    card("Kitchen", "Spiderland"),
                    card("Lounge", "Loveless", PlayState.PAUSED),
                    card("Shed", "Endtroducing")
                )
            )
        )
        sources.zoneFilter = {
            it == ZoneRef.idFor("Sonos", "Kitchen") || it == ZoneRef.idFor("Sonos", "Lounge")
        }

        val rooms = sources.rooms().map { it.zone.name }
        assertEquals(listOf("Kitchen", "Lounge"), rooms)
    }

    @Test
    fun `with no filter set nothing changes at all`() {
        val sources = Sources(listOf(sonos(card("Kitchen", "Spiderland"))))
        assertEquals(1, sources.zones().size)
        assertEquals("Spiderland", sources.nowPlaying(null)?.album)
        assertNotNull(sources.inZone(ZoneRef.idFor("Sonos", "Kitchen")))
    }
}
