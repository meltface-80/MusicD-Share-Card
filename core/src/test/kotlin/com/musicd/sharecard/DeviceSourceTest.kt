package com.musicd.sharecard

import com.musicd.sharecard.device.DeviceAudio
import com.musicd.sharecard.device.DeviceAudio.Access
import com.musicd.sharecard.device.DeviceAudio.Report
import com.musicd.sharecard.device.DeviceAudio.Session
import com.musicd.sharecard.device.DeviceSource
import com.musicd.sharecard.source.PlayState
import com.musicd.sharecard.source.Sources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The phone as a room. The two sessions below are what a real phone sent, with
 * one app playing and another paused.
 */
class DeviceSourceTest {

    // --------------------------------------------------- the observed phone

    /** Its art is in another app's private storage. */
    private val spotify = Session(
        packageName = "com.spotify.music",
        label = "Spotify",
        state = "PLAYING",
        title = "Cognitive Dissident",
        artist = "The The",
        album = "Ensoulment",
        artUri = "content://com.spotify.mobile.android.mediaapi/" +
            "spotify%3Aimage%3Aab67616d0000b2736900383e72eb02bf27bbd482?transformation=NONE",
        artBitmap = "300x300"
    )

    /** Its art is on a public CDN, which the art proxy allows. */
    private val qobuz = Session(
        packageName = "com.qobuz.music",
        label = "Qobuz",
        state = "PAUSED",
        title = "Daahoud (Album Version)",
        artist = "Dizzy Gillespie",
        album = "The Trumpet Summit Meets The Oscar Peterson Big Four",
        artUri = "https://static.qobuz.com/images/covers/32/60/0002521866032_600.jpg",
        artBitmap = "600x600"
    )

    private fun source(
        report: Report,
        enabled: Boolean = false
    ) = DeviceSource(DeviceAudio { report }, { enabled })

    private fun granted(vararg sessions: Session) =
        Report(Access.GRANTED, sessions.toList())

    // ------------------------------------------------------------ the zone

    @Test
    fun `a device that will not answer offers no zone at all`() {
        assertEquals(emptyList<Any>(), source(Report.UNSUPPORTED).zones())
    }

    @Test
    fun `a phone that has not granted access still offers the room`() {
        // Otherwise there is nothing in Settings to switch on.
        val zones = source(Report.DENIED).zones()
        assertEquals(1, zones.size)
        assertEquals("android:this", zones[0].id)
        assertEquals("This device", zones[0].name)
    }

    @Test
    fun `the zone id carries the source prefix like every other`() {
        assertEquals("android", zoneSource(source(granted(spotify)).zones()[0].id))
    }

    @Test
    fun `an app this one knows is named, and no other`() {
        val apps = listOf("com.qobuz.music", "com.aspiro.tidal", "com.spotify.music", "org.example.player")
        assertEquals(
            listOf("qobuz", "tidal", "spotify", ""),
            apps.map { source(granted(qobuz.copy(packageName = it))).nowPlaying(null)!!.service }
        )
    }

    private fun zoneSource(id: String) = id.substringBefore(':')

    // -------------------------------------------- which app wins, and why

    @Test
    fun `playing beats paused even when both describe a full record`() {
        // Both have an album and an artist, so quality alone is a tie.
        val playing = source(granted(spotify, qobuz)).nowPlaying(null)
        assertNotNull(playing)
        assertEquals("Ensoulment", playing!!.album)
        assertEquals(PlayState.PLAYING, playing.state)
    }

    @Test
    fun `the order Android gave them does not decide it`() {
        val playing = source(granted(qobuz, spotify)).nowPlaying(null)
        assertEquals("Ensoulment", playing?.album)
    }

    @Test
    fun `a fuller record beats a thinner one when both are playing`() {
        val thin = spotify.copy(packageName = "org.thin", album = "", artist = "")
        val playing = source(granted(thin, qobuz.copy(state = "PLAYING"))).nowPlaying(null)
        assertEquals("The Trumpet Summit Meets The Oscar Peterson Big Four", playing?.album)
    }

    @Test
    fun `a paused app still makes a card when nothing is playing`() {
        val playing = source(granted(qobuz)).nowPlaying(null)
        assertEquals(PlayState.PAUSED, playing?.state)
        assertEquals("Dizzy Gillespie", playing?.artist)
    }

    @Test
    fun `a session describing nothing is never drawn`() {
        val empty = Session(packageName = "com.example", state = "PLAYING")
        assertNull(source(granted(empty)).nowPlaying(null))
    }

    @Test
    fun `buffering counts as playing`() {
        val loading = spotify.copy(state = "BUFFERING")
        assertEquals(PlayState.PLAYING, source(granted(loading, qobuz)).nowPlaying(null)?.state)
    }

    @Test
    fun `a state nobody recognises is UNKNOWN and not silence`() {
        // DeviceSessions writes this for a code it does not know.
        val odd = spotify.copy(state = "state 7")
        assertEquals(PlayState.UNKNOWN, source(granted(odd)).nowPlaying(null)?.state)
    }

    // ------------------------------------------------------------- the art

    @Test
    fun `a public https cover is carried through to the card`() {
        val playing = source(granted(qobuz)).nowPlaying(null)
        assertEquals(
            "https://static.qobuz.com/images/covers/32/60/0002521866032_600.jpg",
            playing?.artUrl
        )
    }

    @Test
    fun `a content uri is never handed to the art proxy`() {
        // The proxy would refuse it on every card.
        val playing = source(granted(spotify)).nowPlaying(null)
        assertFalse(playing?.artUrl.orEmpty(), playing?.artUrl.orEmpty().contains("content://"))
        assertTrue(playing?.artUrl.orEmpty(), playing?.artUrl.orEmpty().startsWith("https://"))
    }

    @Test
    fun `OBSERVED every spotify art uri resolves to the same cdn`() {
        val uris = listOf(
            "content://com.spotify.mobile.android.mediaapi/image/" +
                "ab67616d0000b273c00d72d7d364109a77666c8c?cdn=i.scdn.co&transformation=NONE"
                to "ab67616d0000b273c00d72d7d364109a77666c8c",
            "content://com.spotify.mobile.android.mediaapi/" +
                "spotify%3Aimage%3Aab67616d0000b2736900383e72eb02bf27bbd482?transformation=NONE"
                to "ab67616d0000b2736900383e72eb02bf27bbd482",
            "content://com.spotify.mobile.android.mediaapi/" +
                "spotify%3Aimage%3Aab67616d0000b27391365dd68cca9986eea8587f?transformation=NONE"
                to "ab67616d0000b27391365dd68cca9986eea8587f"
        )
        for ((uri, id) in uris) {
            assertEquals(
                "the path around the id differs between dumps and must not be parsed",
                "https://i.scdn.co/image/$id",
                DeviceSource.artUrl(uri)
            )
        }
    }

    @Test
    fun `the card carries the reconstructed cover`() {
        val playing = source(granted(spotify)).nowPlaying(null)
        assertEquals(
            "https://i.scdn.co/image/ab67616d0000b2736900383e72eb02bf27bbd482",
            playing?.artUrl
        )
    }

    @Test
    fun `a cdn named by another app is never used`() {
        // Any app can write that parameter, so it may not choose a host for this
        // one to fetch. The host is ours and only the id is theirs.
        val hostile = "content://com.spotify.mobile.android.mediaapi/image/" +
            "ab67616d0000b273c00d72d7d364109a77666c8c?cdn=evil.example.com"
        assertEquals(
            "https://i.scdn.co/image/ab67616d0000b273c00d72d7d364109a77666c8c",
            DeviceSource.artUrl(hostile)
        )
    }

    @Test
    fun `another app's content uri yields nothing rather than a guess`() {
        val other = "content://com.example.player/image/" +
            "ab67616d0000b273c00d72d7d364109a77666c8c"
        assertEquals("", DeviceSource.artUrl(other))
    }

    @Test
    fun `a spotify uri with no id in it yields nothing`() {
        assertEquals("", DeviceSource.artUrl("content://com.spotify.mobile.android.mediaapi/image/"))
        // Exactly 40 characters is an id; 40 taken out of a longer run is not.
        // The tail is there because every real address has one.
        val short = "content://com.spotify.x/" + "a".repeat(39) + "?x=1"
        val long = "content://com.spotify.x/" + "a".repeat(41) + "?x=1"
        assertEquals("", DeviceSource.artUrl(short))
        assertEquals("", DeviceSource.artUrl(long))
        assertEquals("", DeviceSource.artUrl("content://com.spotify.x/" + "a".repeat(41)))
    }

    @Test
    fun `an https cover is still carried through untouched`() {
        assertEquals(
            "https://static.qobuz.com/images/covers/32/60/0002521866032_600.jpg",
            DeviceSource.artUrl("https://static.qobuz.com/images/covers/32/60/0002521866032_600.jpg")
        )
    }

    @Test
    fun `no LAN host is ever allowed on a session's say-so`() {
        // A session's metadata is written by another app.
        assertEquals(emptyList<String>(), source(granted(qobuz)).artHosts().toList())
    }

    // -------------------------------------- this phone, ahead of the house

    /** Spotify Connect to a speaker: playing here, heard somewhere else. */
    private val casting = spotify.copy(remote = true)

    @Test
    fun `music coming out of this phone is what here answers`() {
        val here = source(granted(spotify, qobuz)).here()
        assertEquals("Ensoulment", here?.album)
        assertEquals("android:this", here?.zoneId)
    }

    @Test
    fun `OBSERVED Spotify's Lossless is not on the card for this phone`() {
        val playing = spotify.copy(artist = "Iron Maiden • Lossless", album = "Iron Maiden (2015 Remaster)")
        val here = Sources(listOf(source(granted(playing)))).here()
        assertEquals("Iron Maiden", here?.artist)
        assertEquals("nor that it is a reissue", "Iron Maiden", here?.album)
    }

    @Test
    fun `an app steering a speaker is not this phone playing`() {
        // Its music is in a room that has a source of its own.
        assertNull(source(granted(casting)).here())
    }

    @Test
    fun `a paused app does not speak over a house that is playing`() {
        assertNull(source(granted(qobuz)).here())
    }

    @Test
    fun `a bare title is not worth interrupting the house for`() {
        // A video or a voice note. It is still a card when it is all there is.
        val clip = Session(packageName = "org.clips", state = "PLAYING", title = "Clip 12")
        assertNull(source(granted(clip)).here())
        assertNotNull(source(granted(clip)).nowPlaying(null))
    }

    @Test
    fun `here is silent until Android allows it`() {
        assertNull(source(Report(Access.DENIED, listOf(spotify))).here())
        assertNull(source(Report.UNSUPPORTED).here())
    }

    @Test
    fun `music on this phone beats an app steering another device`() {
        // The same state and quality, with the remote one listed first.
        val local = qobuz.copy(state = "PLAYING")
        assertEquals("Dizzy Gillespie", source(granted(casting, local)).nowPlaying(null)?.artist)
        // With nothing else it is still an answer.
        assertEquals("The The", source(granted(casting)).nowPlaying(null)?.artist)
    }

    @Test
    fun `the button and the sentence agree about whether there is anything to do`() {
        for (report in listOf(Report.DENIED, Report.UNSUPPORTED, granted(spotify))) {
            for (on in listOf(true, false)) {
                val it = source(report, enabled = on)
                assertEquals("$report enabled=$on", it.notice() != null, it.needsAccess())
            }
        }
        assertTrue(source(Report.DENIED, enabled = true).needsAccess())
    }

    // ----------------------------------------------------- the named zone

    @Test
    fun `a zone belonging to another source is refused`() {
        assertNull(source(granted(spotify)).nowPlaying("RINCON_12345"))
    }

    @Test
    fun `the room answers when it is named`() {
        assertNotNull(source(granted(spotify)).nowPlaying("this"))
    }

    @Test
    fun `nothing is answered without the permission`() {
        assertNull(source(Report(Access.DENIED, listOf(spotify))).nowPlaying(null))
        assertNull(source(Report(Access.UNSUPPORTED, listOf(spotify))).nowPlaying(null))
    }

    // ---------------------------------------------------------- the notice

    @Test
    fun `the grant is asked for only once the room is switched on`() {
        // Rooms are opt-in, so before that nobody has asked for this one.
        assertNull(source(Report.DENIED, enabled = false).notice())
        val asked = source(Report.DENIED, enabled = true).notice()
        assertNotNull(asked)
        assertTrue(asked!!.contains("Notification access"))
        assertTrue("it must name the way past restricted settings", asked.contains("restricted"))
    }

    @Test
    fun `a granted phone and one that will not answer both say nothing`() {
        assertNull(source(granted(spotify), enabled = true).notice())
        assertNull(source(Report.UNSUPPORTED, enabled = true).notice())
    }

    // ----------------------------------------------------- the diagnostics

    @Test
    fun `the report names the app that won and does not repeat the list`() {
        // Every session is listed in a section of its own; this says which won.
        val lines = source(granted(spotify, qobuz)).diagnostics().joinToString("\n")
        assertTrue(lines, lines.contains("2 app(s)"))
        assertTrue(lines, lines.contains("Ensoulment"))
        assertFalse(lines, lines.contains("com.qobuz.music"))
    }

    @Test
    fun `a refused permission reads differently from a quiet phone`() {
        val denied = source(Report.DENIED).diagnostics().joinToString("\n")
        val quiet = source(granted()).diagnostics().joinToString("\n")
        assertTrue(denied, denied.contains("not granted"))
        assertFalse(quiet, quiet.contains("not granted"))
        assertNotEquals(denied, quiet)
    }

    private fun assertNotEquals(a: String, b: String) =
        assertTrue("both read \"$a\"", a != b)
}
