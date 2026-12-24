package com.musicd.sharecard

import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Sources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every room, each asked about itself: what the chooser grid is drawn from. */
class RoomsTest {

    @Test
    fun `a silent room is listed, not dropped`() {
        val sources = Sources(
            listOf(
                FakeSource(
                    "Sonos",
                    mapOf(
                        "Kitchen" to playing("Sonos", "Kitchen", "Blue", "Joni Mitchell"),
                        "Study" to playing("Sonos", "Study", state = PlayState.STOPPED)
                    )
                )
            )
        )

        val rooms = sources.rooms()
        assertEquals(2, rooms.size)
        // Left out, it would look as if it had dropped off the network.
        val study = rooms.single { it.zone.name == "Study" }
        assertNull("a stopped room describing nothing has no answer", study.playing)
        assertEquals("Blue", rooms.single { it.zone.name == "Kitchen" }.playing?.album)
    }

    @Test
    fun `one room seen by two sources is ONE tile, and Roon supplies it`() {
        // Roon playing to a Sonos speaker is seen by both.
        val sources = Sources(
            listOf(
                FakeSource(
                    "Roon",
                    mapOf("Stereo Fives" to playing("Roon", "Stereo Fives", "Ænima", "TOOL"))
                ),
                FakeSource(
                    "Sonos",
                    mapOf(
                        "Stereo Fives" to playing(
                            "Sonos", "Stereo Fives",
                            track = "Roon19fd926d031b41739a2ba36854671c"
                        )
                    )
                )
            )
        )

        val rooms = sources.rooms()
        assertEquals("two sources, one room, one tile", 1, rooms.size)
        assertEquals("Roon", rooms[0].zone.source)
        assertEquals("Ænima", rooms[0].playing?.album)
    }

    @Test
    fun `two rooms genuinely on stay two tiles`() {
        val sources = Sources(
            listOf(
                FakeSource(
                    "Sonos",
                    mapOf(
                        "Kitchen" to playing("Sonos", "Kitchen", "Blue", "Joni Mitchell"),
                        "Study" to playing("Sonos", "Study", "Spiderland", "Slint")
                    )
                )
            )
        )

        val rooms = sources.rooms()
        assertEquals(2, rooms.count { it.playing?.state?.isPlaying == true })
    }

    @Test
    fun `a room collapses on its name however it is punctuated or cased`() {
        val sources = Sources(
            listOf(
                FakeSource(
                    "Roon",
                    mapOf("Stereo Fives" to playing("Roon", "Stereo Fives", "Ænima", "TOOL"))
                ),
                FakeSource(
                    "Sonos",
                    mapOf("stereo-fives" to playing("Sonos", "stereo-fives", track = "hash"))
                )
            )
        )

        assertEquals(1, sources.rooms().size)
    }

    @Test
    fun `a room under two DIFFERENT names is two tiles, and that limit is deliberate`() {
        // Nothing here can know they are one speaker, and a spare tile is
        // better than wrongly hiding a room.
        val sources = Sources(
            listOf(
                FakeSource(
                    "Roon",
                    mapOf("Study" to playing("Roon", "Study", "Ænima", "TOOL"))
                ),
                FakeSource(
                    "Sonos",
                    mapOf("Office" to playing("Sonos", "Office", track = "hash"))
                )
            )
        )

        assertEquals(2, sources.rooms().size)
    }

    @Test
    fun `a paused room is listed but does not count as on`() {
        val sources = Sources(
            listOf(
                FakeSource(
                    "Sonos",
                    mapOf(
                        "Kitchen" to playing("Sonos", "Kitchen", "Blue", "Joni Mitchell"),
                        "Study" to playing(
                            "Sonos", "Study", "Spiderland", "Slint", state = PlayState.PAUSED
                        )
                    )
                )
            )
        )

        val rooms = sources.rooms()
        assertEquals(2, rooms.size)
        // One room ON is not a choice, so this house still draws a card.
        assertEquals(1, rooms.count { it.playing?.state?.isPlaying == true })
        assertTrue(rooms.any { it.zone.name == "Study" && it.playing?.album == "Spiderland" })
    }
}
