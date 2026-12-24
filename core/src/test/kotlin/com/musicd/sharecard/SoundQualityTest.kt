package com.musicd.sharecard

import com.musicd.sharecard.library.SoundQuality
import com.musicd.sharecard.source.Sources
import org.junit.Assert.assertEquals
import org.junit.Test

/** What an app says of the sound is no part of the name beside it. */
class SoundQualityTest {

    @Test
    fun `OBSERVED Spotify writes it after the act`() {
        assertEquals("Iron Maiden", SoundQuality.strip("Iron Maiden • Lossless"))
    }

    @Test
    fun `formats, bit depths and rates go, however they are set apart`() {
        for (label in listOf(
            " • Hi-Res", " • Hi-Res Lossless", " · HiFi", " | FLAC", " • 24-bit/96 kHz",
            " • 16 bit · 44.1kHz", " • 320 kbps", " (24/192)", " [FLAC 24bit]", " (Hi-Res Audio)",
            " • Dolby Atmos", " • Lossless • 24-Bit"
        )) assertEquals(label, "Kind of Blue", SoundQuality.strip("Kind of Blue$label"))
    }

    @Test
    fun `what belongs to the name stays`() {
        for (name in listOf(
            "Iron Maiden (2015 Remaster)", "Lossless", "Master of Puppets", "Live (24/10)", "HD",
            "Sigur Rós • Ágætis byrjun", "Album (Deluxe Edition)", "Hi-Fi Way", "In Lossless", "16-Bit",
            "MP3 • MP3 Player", "Kind of Blue (Mono)"
        )) assertEquals(name, SoundQuality.strip(name))
    }

    @Test
    fun `an edition is not on a card either, and stays on nothing but an album`() {
        val study = playing("Roon", "Study", album = "Iron Maiden (2015 Remaster)", artist = "Mono (Limited)")
        val answer = Sources(listOf(FakeSource("Roon", mapOf("Study" to study)))).nowPlaying(null)
        assertEquals("Iron Maiden" to "Mono (Limited)", answer?.album to answer?.artist)
    }

    @Test
    fun `no service gets it on to a card, however it was asked`() {
        val study = playing(
            "Roon", "Study",
            album = "Killers [24-bit/96kHz]", artist = "Iron Maiden • Lossless", track = "Wrathchild • Lossless"
        )
        val sources = Sources(listOf(FakeSource("Roon", mapOf("Study" to study))))
        val answers = listOf(
            sources.nowPlaying(null), sources.nowPlaying("roon:Study"),
            sources.inZone("roon:Study"), sources.rooms().single().playing
        )
        for (it in answers) {
            assertEquals(listOf("Killers", "Iron Maiden", "Wrathchild"), listOf(it?.album, it?.artist, it?.track))
        }
    }
}
