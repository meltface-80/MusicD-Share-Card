package com.musicd.sharecard

import com.musicd.sharecard.roon.RoonRows
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Which row of a Roon screen is the record, and which action may be invoked on it.
 *
 * The shapes are the documented ones, because there is no Roon Core to test against.
 * One of them is marked as taken from a real Core.
 */
class RoonRowsTest {

    private fun items(vararg rows: String) = JSONArray("[" + rows.joinToString(",") + "]")

    private fun row(title: String, subtitle: String = "", hint: String = "list", key: String = "k") =
        """{"title":"$title","subtitle":"$subtitle","hint":"$hint","item_key":"$key"}"""

    // -------------------------------------------------------- the search page

    @Test
    fun `the Albums grouping is the one opened`() {
        val results = items(
            row("Artists", key = "a"),
            row("Albums", key = "b"),
            row("Tracks", key = "c")
        )
        assertEquals("b", RoonRows.pickAlbumsHeading(results)!!.getString("item_key"))
    }

    @Test
    fun `a single grouping is taken even when it is not called Albums`() {
        // The heading is in the language of the installation.
        val results = items(row("Alben", key = "only"))
        assertEquals("only", RoonRows.pickAlbumsHeading(results)!!.getString("item_key"))
    }

    @Test
    fun `several groupings and none named Albums is not a guess`() {
        val results = items(row("Kunstner", key = "a"), row("Spor", key = "b"))
        assertNull(RoonRows.pickAlbumsHeading(results))
    }

    @Test
    fun `nothing at all is nothing`() {
        assertNull(RoonRows.pickAlbumsHeading(JSONArray()))
    }

    // ------------------------------------------------------- the right record

    @Test
    fun `the album is matched on its name and its artist`() {
        val albums = items(
            row("Spiderland", "Bastro", key = "wrong-act"),
            row("Spiderland", "Slint", key = "right"),
            row("Tweez", "Slint", key = "wrong-record")
        )
        assertEquals("right", RoonRows.pickAlbum(albums, "Spiderland", "Slint")!!
            .getString("item_key"))
    }

    @Test
    fun `a reissue still counts as the record`() {
        val albums = items(row("Spiderland (Remastered)", "Slint", key = "reissue"))
        assertEquals("reissue", RoonRows.pickAlbum(albums, "Spiderland", "Slint")!!
            .getString("item_key"))
    }

    @Test
    fun `a record by somebody else is refused`() {
        val albums = items(row("Cult", "Static-X", key = "stranger"))
        assertNull(RoonRows.pickAlbum(albums, "Cult", "To/Die/For"))
    }

    @Test
    fun `no artist to check against falls back to the title alone`() {
        val albums = items(row("Spiderland", "", key = "only"))
        assertEquals("only", RoonRows.pickAlbum(albums, "Spiderland", "")!!
            .getString("item_key"))
    }

    @Test
    fun `a row that names nobody is matched on its title`() {
        // A box set or a soundtrack may have no artist in its subtitle.
        val albums = items(row("Rattle And Hum", "", key = "a"))
        assertEquals("a", RoonRows.pickAlbum(albums, "Rattle And Hum", "U2")?.getString("item_key"))
    }

    @Test
    fun `a row that names somebody else is still refused`() {
        val albums = items(row("Cult", "Static-X", key = "stranger"))
        assertNull(RoonRows.pickAlbum(albums, "Cult", "To/Die/For"))
    }

    @Test
    fun `two rows naming nobody are a coin toss and neither is taken`() {
        val albums = items(
            row("Rattle And Hum", "", key = "a"),
            row("Rattle And Hum", "", key = "b")
        )
        assertNull(
            "no queue beats the wrong record",
            RoonRows.pickAlbum(albums, "Rattle And Hum", "U2")
        )
    }

    @Test
    fun `the library's edition and the suggestion's need not agree`() {
        val albums = items(row("Ignition (2008 Remaster)", "The Offspring", key = "lib"))
        assertEquals("lib",
            RoonRows.pickAlbum(albums, "Ignition", "The Offspring")?.getString("item_key"))
        val plain = items(row("Ignition", "The Offspring", key = "lib2"))
        assertEquals("lib2",
            RoonRows.pickAlbum(plain, "Ignition (2008 Remaster)", "The Offspring")?.getString("item_key"))
    }

    @Test
    fun `a four-name credit does not stop the row matching`() {
        val albums = items(row("Cal Tjader-Stan Getz Sextet", "Stan Getz", key = "x"))
        assertEquals("x", RoonRows.pickAlbum(
            albums, "Cal Tjader-Stan Getz Sextet",
            "Stan Getz / Cal Tjader / Alan Jay Lerner / Frederick Loewe"
        )?.getString("item_key"))
    }

    // ----------------------------------------------------- the action to invoke

    @Test
    fun `Queue is taken and Play Now is not`() {
        // Play Now comes first in Roon's menu, and would stop what is playing.
        val actions = items(
            row("Play Now", hint = "action", key = "play"),
            row("Play From Here", hint = "action", key = "from-here"),
            row("Add Next", hint = "action", key = "next"),
            row("Queue", hint = "action", key = "queue"),
            row("Start Radio", hint = "action", key = "radio")
        )
        assertEquals("queue", RoonRows.pickQueueAction(actions)!!.getString("item_key"))
    }

    @Test
    fun `no Queue action means nothing is invoked at all`() {
        // This is also what an installation in another language gets.
        val actions = items(
            row("Play Now", hint = "action", key = "play"),
            row("Add Next", hint = "action", key = "next")
        )
        assertNull(RoonRows.pickQueueAction(actions))
    }

    @Test
    fun `something merely containing the word Queue is not the Queue action`() {
        val actions = items(
            row("Play Now and Clear Queue", hint = "action", key = "danger"),
            row("Queue All", hint = "action", key = "also-not-it")
        )
        assertNull(
            "only an action titled exactly Queue may be invoked",
            RoonRows.pickQueueAction(actions)
        )
    }

    @Test
    fun `an action with no key cannot be invoked`() {
        val actions = JSONArray("""[{"title":"Queue","hint":"action"}]""")
        assertNull(RoonRows.pickQueueAction(actions))
    }

    @Test
    fun `the action list is found by its hint, not its label`() {
        val screen = items(
            row("Tracks", hint = "list", key = "tracks"),
            row("Play Album", hint = "action_list", key = "menu")
        )
        assertEquals("menu", RoonRows.pickActionList(screen)!!.getString("item_key"))
    }

    @Test
    fun `a screen with no action list offers nothing`() {
        assertNull(RoonRows.pickActionList(items(row("Tracks", hint = "list"))))
    }

    // -------------------------------------------------------- what Roon answered

    private fun reply(vararg pairs: Pair<String, Any?>) =
        JSONObject().apply { pairs.forEach { (k, v) -> if (v != null) put(k, v) } }

    @Test
    fun `a list answer is how the chain goes on`() {
        assertNull(RoonRows.refused(reply("action" to "list"), expectList = true))
    }

    @Test
    fun `an error is reported in Roon's own words`() {
        val why = RoonRows.refused(
            reply("is_error" to true, "message" to "Zone is not available"),
            expectList = true
        )
        assertEquals("Zone is not available", why)
    }

    @Test
    fun `is_error written as the number 1 is still an error`() {
        // org.json's optBoolean reads the number 1 as false.
        assertNotNull(RoonRows.refused(reply("is_error" to 1, "message" to "No"), expectList = true))
        assertNotNull(RoonRows.refused(reply("is_error" to "true"), expectList = true))
        assertNull(RoonRows.refused(reply("is_error" to 0, "action" to "list"), expectList = true))
    }

    @Test
    fun `a message where a list was expected does not go on to load a stale one`() {
        val why = RoonRows.refused(
            reply("action" to "message", "message" to "This is not available"),
            expectList = true
        )
        assertEquals(
            "a browse that answered in words left the PREVIOUS screen loaded, and " +
                "the reason reported was whichever later step then failed",
            "This is not available", why
        )
    }

    @Test
    fun `the performed action answers in words, and that is success`() {
        assertNull(
            RoonRows.refused(
                reply("action" to "message", "message" to "Added 12 tracks to queue"),
                expectList = false
            )
        )
        assertNotNull(
            RoonRows.refused(
                reply("action" to "message", "message" to "Zone is not available", "is_error" to true),
                expectList = false
            )
        )
    }

    @Test
    fun `an answer with no action at all is not taken for a list`() {
        assertNotNull(RoonRows.refused(reply("message" to "nothing here"), expectList = true))
        assertNotNull(RoonRows.refused(reply(), expectList = true))
    }

    // --------------------------------- a search result that opens onto the album

    // A matched row can open a screen with one row on it, which is the album again.

    @Test
    fun `a wrapper screen holding the same record is opened`() {
        // What a real Core sent.
        val screen = items(row("Ignition", "The Offspring", hint = "list", key = "real"))
        assertEquals("real", RoonRows.pickSameRecord(screen, "Ignition")?.getString("item_key"))
    }

    @Test
    fun `the edition on either side does not stop the descent`() {
        val screen = items(row("Ignition (2008 Remaster)", "The Offspring", key = "real"))
        assertEquals("real", RoonRows.pickSameRecord(screen, "Ignition")?.getString("item_key"))
    }

    @Test
    fun `a screen of tracks is not descended into`() {
        // Opening one of these would queue a single track.
        val tracks = items(
            row("Session", "The Offspring", key = "t1"),
            row("We Are One", "The Offspring", key = "t2"),
            row("Burn It Up", "The Offspring", key = "t3")
        )
        assertNull(RoonRows.pickSameRecord(tracks, "Ignition"))
    }

    @Test
    fun `two records sharing the name end the walk rather than being guessed between`() {
        val screen = items(
            row("Ignition", "The Offspring", key = "a"),
            row("Ignition", "Brothers Osborne", key = "b")
        )
        assertNull(RoonRows.pickSameRecord(screen, "Ignition"))
    }

    @Test
    fun `an action list is not something to descend into`() {
        // It is what the walk is looking for.
        val screen = items(row("Ignition", "The Offspring", hint = "action_list", key = "acts"))
        assertNull(RoonRows.pickSameRecord(screen, "Ignition"))
    }

    @Test
    fun `a row with no key cannot be opened`() {
        val screen = JSONArray("""[{"title":"Ignition","subtitle":"The Offspring","hint":"list"}]""")
        assertNull(RoonRows.pickSameRecord(screen, "Ignition"))
    }
}
