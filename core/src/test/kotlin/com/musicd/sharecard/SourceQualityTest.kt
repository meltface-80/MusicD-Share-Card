package com.musicd.sharecard

import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Sources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The best answer wins, not the first one.
 *
 * Roon streaming to a Sonos speaker is seen by both sources, and both say
 * "playing". Only Roon knows the record, so the answers are ranked by how much
 * they say, even when it is the speaker's zone that was picked.
 */
class SourceQualityTest {

    @Test
    fun `Roon wins for a room the user picked on Sonos`() {
        val sources = Sources(
            listOf(
                FakeSource(
                    "Roon",
                    mapOf("Stereo Fives" to playing("Roon", "Stereo Fives", "Ænima", "TOOL"))
                ),
                FakeSource(
                    "Sonos",
                    // All the speaker can say about a Roon stream.
                    mapOf("Stereo Fives" to playing("Sonos", "Stereo Fives"))
                )
            )
        )
        val best = sources.nowPlaying("sonos:Stereo Fives")
        assertEquals("Roon", best?.source)
        assertEquals("Ænima", best?.album)
        assertEquals("TOOL", best?.artist)
    }

    /** Ranking must not depend on the session id being recognised as one. */
    @Test
    fun `a hash that slipped through still loses to a real album and artist`() {
        val sources = Sources(
            listOf(
                FakeSource(
                    "Roon",
                    mapOf("Fives" to playing("Roon", "Fives", "Ænima", "TOOL"))
                ),
                FakeSource(
                    "Sonos",
                    mapOf("Fives" to playing("Sonos", "Fives", album = "Roon19fd926d031b4173x"))
                )
            )
        )
        assertEquals("Ænima", sources.nowPlaying("sonos:Fives")?.album)
    }

    @Test
    fun `a full answer from the chosen room short-circuits, disturbing nobody`() {
        val roon = FakeSource(
            "Roon", mapOf("Fives" to playing("Roon", "Fives", "Ænima", "TOOL"))
        )
        val sonos = FakeSource("Sonos", mapOf("Kitchen" to playing("Sonos", "Kitchen", "Blue", "Joni")))
        val sources = Sources(listOf(roon, sonos))

        assertEquals("Ænima", sources.nowPlaying("roon:Fives")?.album)
        assertEquals("the other source must not be asked", 0, sonos.askedFor.size)
    }

    @Test
    fun `a playing room still beats a fuller paused one`() {
        val sources = Sources(
            listOf(
                FakeSource(
                    "Roon",
                    mapOf("Study" to playing("Roon", "Study", "Old", "Artist", state = PlayState.PAUSED))
                ),
                FakeSource(
                    "Sonos",
                    mapOf("Kitchen" to playing("Sonos", "Kitchen", "Now", "Someone"))
                )
            )
        )
        assertEquals("Now", sources.nowPlaying()?.album)
    }

    @Test
    fun `an answer describing nothing at all is not offered as a card`() {
        val sources = Sources(
            listOf(FakeSource("Sonos", mapOf("Fives" to playing("Sonos", "Fives"))))
        )
        val best = sources.nowPlaying("sonos:Fives")
        assertTrue(best == null || !best.isEmpty)
    }

    @Test
    fun `an artist with no album beats a title with neither`() {
        val sources = Sources(
            listOf(
                FakeSource("Roon", mapOf("A" to playing("Roon", "A", track = "Some Track"))),
                FakeSource("Sonos", mapOf("B" to playing("Sonos", "B", artist = "Bill Callahan")))
            )
        )
        assertEquals("Bill Callahan", sources.nowPlaying()?.artist)
    }
}
