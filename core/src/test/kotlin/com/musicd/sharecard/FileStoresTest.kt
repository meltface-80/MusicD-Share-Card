package com.musicd.sharecard

import com.musicd.sharecard.log.EventLog
import com.musicd.sharecard.meta.FileCacheStore
import com.musicd.sharecard.roon.FileTokenStore
import com.musicd.sharecard.settings.FilePin
import com.musicd.sharecard.spotify.FileSpotifyStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The three things this app writes to disk.
 *
 * THEY HAD NO TESTS AT ALL until they moved into :core, because they lived in
 * `app/`, where the compiler is the only thing that ever looks. Their one
 * Android-shaped line was asking a Context where `filesDir` is; everything else
 * — the file format, what a corrupt file costs, whether a pair survives a
 * restart — was parsing, which is the part that can be wrong.
 *
 * The theme of every case here is the same: LOSING THE CONTENTS IS ALLOWED,
 * THROWING IS NOT. A bad token costs one tap in Roon; a bad cache costs one
 * slow lookup. Either of them taking the process down costs the app.
 */
class FileStoresTest {

    @get:Rule
    val temp = TemporaryFolder()

    // --------------------------------------------------------- Roon's token

    @Test
    fun `a pairing survives a restart`() {
        val file = File(temp.root, "roon.json")
        FileTokenStore(file).apply {
            saveToken("core-1", "token-1")
            saveLastCore("192.168.0.9", 9330)
        }
        // A second instance is the restart: nothing is carried in memory.
        val reopened = FileTokenStore(file)
        assertEquals("token-1", reopened.tokenFor("core-1"))
        assertEquals("192.168.0.9" to 9330, reopened.lastCore())
    }

    @Test
    fun `an unknown core has no token`() {
        val store = FileTokenStore(File(temp.root, "roon.json"))
        store.saveToken("core-1", "token-1")
        assertNull(store.tokenFor("core-2"))
    }

    @Test
    fun `forgetting the last core does not forget the token`() {
        val file = File(temp.root, "roon.json")
        val store = FileTokenStore(file)
        store.saveToken("core-1", "token-1")
        store.saveLastCore("192.168.0.9", 9330)
        store.forgetLastCore()
        assertNull(store.lastCore())
        // The token is what stops Roon asking for approval again, and moving
        // house is not a reason to re-approve.
        assertEquals("token-1", FileTokenStore(file).tokenFor("core-1"))
    }

    @Test
    fun `a corrupt token file pairs again rather than throwing`() {
        val file = File(temp.root, "roon.json")
        file.writeText("{ this is not json")
        val store = FileTokenStore(file)
        assertNull(store.tokenFor("core-1"))
        assertNull(store.lastCore())
        // And it is writable again afterwards.
        store.saveToken("core-1", "token-1")
        assertEquals("token-1", FileTokenStore(file).tokenFor("core-1"))
    }

    @Test
    fun `a missing directory is created rather than refused`() {
        // A first run with nothing there must not lose the pairing it just
        // made.
        val file = File(File(temp.root, "never/made"), "roon.json")
        FileTokenStore(file).saveToken("core-1", "token-1")
        assertEquals("token-1", FileTokenStore(file).tokenFor("core-1"))
    }

    @Test
    fun `a json null is not a token and not a host`() {
        // THE ANDROID org.json RETURNS THE LITERAL TEXT "null" HERE and the
        // desktop one does not, which is why JsonSafeTest scans the source
        // rather than running anything. On a device that shipped as a token
        // reading "null" handed to Roon, and a pairing that looks present and
        // is not. These files only came under that scan when they moved into
        // :core; in app/ nothing was looking.
        val file = File(temp.root, "roon.json")
        file.writeText("""{"tokens":{"core-1":null},"host":null,"port":9330}""")
        val store = FileTokenStore(file)
        assertNull(store.tokenFor("core-1"))
        assertNull(store.lastCore())
    }

    // -------------------------------------------------------------- the PIN

    private val pinFile get() = File(temp.root, "pin.txt")
    private val oldFile get() = File(temp.root, "webhooks.json")

    @Test
    fun `the PIN is made once and kept`() {
        val first = FilePin(pinFile, oldFile).read()
        assertTrue(first, first.matches(Regex("[0-9]{6}")))
        assertEquals(first, FilePin(pinFile, oldFile).read())
    }

    @Test
    fun `a PIN from an older version is kept, and the addresses beside it are deleted`() {
        oldFile.writeText("""{"pin":"482913","webhooks":[{"id":"a","url":"https://discord.com/api/webhooks/1/aaa"}]}""")
        assertEquals("482913", FilePin(pinFile, oldFile).read())
        assertFalse("the addresses are still on the phone", oldFile.exists())
        assertEquals("482913", FilePin(pinFile, oldFile).read())
    }

    @Test
    fun `an old file brought back by a backup is deleted and does not change the PIN`() {
        val first = FilePin(pinFile, oldFile).read()
        oldFile.writeText("""{"pin":"482913"}""")
        assertEquals(first, FilePin(pinFile, oldFile).read())
        assertFalse(oldFile.exists())
    }

    @Test
    fun `an old file that says nothing of a PIN is deleted all the same`() {
        for (text in listOf("", "{", "{}", """{"pin":null}""", """{"pin":"12"}""")) {
            pinFile.delete()
            oldFile.writeText(text)
            assertEquals(text, 6, FilePin(pinFile, oldFile).read().length)
            assertFalse(text, oldFile.exists())
        }
    }

    /** A folder in the file's place is a write that fails, as a full disk would. */
    @Test
    fun `a PIN that cannot be written still holds, and stays where it was`() {
        File(pinFile, "in the way").mkdirs()
        oldFile.writeText("""{"pin":"482913"}""")
        val pin = FilePin(pinFile, oldFile)
        assertEquals("482913", pin.read())
        assertEquals("482913", pin.read())
        assertTrue("the only copy of the PIN is gone", oldFile.exists())
    }

    @Test
    fun `one that could not be written is still the same each time it is asked for`() {
        File(pinFile, "in the way").mkdirs()
        val pin = FilePin(pinFile, oldFile)
        assertEquals(pin.read(), pin.read())
    }

    /** Android's words for damaged JSON quote all of it. Here they do not, so this asks for none of them. */
    @Test
    fun `a damaged file with a credential in it is named in the log and not quoted`() {
        val log = EventLog(temp.newFolder("log"))
        Log.sink = log
        try {
            for (name in listOf("roon.json", "spotify.json", "webhooks.json")) {
                File(temp.root, name).writeText("{ s3cret")
            }
            FileTokenStore(File(temp.root, "roon.json")).tokenFor("core-1")
            FileSpotifyStore(File(temp.root, "spotify.json")).read()
            FilePin(pinFile, oldFile).read()
        } finally {
            Log.sink = null
        }
        val said = String(log.tail()).lines().filter { "could not read" in it }
        assertEquals(said.toString(), 3, said.size)
        for (line in said) assertTrue(line, line.contains(Regex("""\.json: JSONException(,|$)""")))
    }

    // ---------------------------------------------------------- the caches

    @Test
    fun `what a lookup found survives a restart`() {
        val dir = File(temp.root, "cache")
        FileCacheStore(dir).apply {
            put("extras", "spiderland|slint", """{"year":1991}""")
            flush()
        }
        assertEquals(
            mapOf("spiderland|slint" to """{"year":1991}"""),
            FileCacheStore(dir).load("extras")
        )
    }

    @Test
    fun `namespaces do not see each other`() {
        val dir = File(temp.root, "cache")
        val store = FileCacheStore(dir)
        store.put("extras", "k", "1")
        store.put("pitchfork", "k", "2")
        store.flush()
        val reopened = FileCacheStore(dir)
        assertEquals("1", reopened.load("extras")["k"])
        assertEquals("2", reopened.load("pitchfork")["k"])
    }

    @Test
    fun `removing is written out too`() {
        val dir = File(temp.root, "cache")
        val store = FileCacheStore(dir)
        store.put("extras", "k", "1")
        store.flush()
        store.remove("extras", "k")
        store.flush()
        assertTrue(FileCacheStore(dir).load("extras").isEmpty())
    }

    @Test
    fun `a cache file from another version starts empty rather than failing`() {
        val dir = File(temp.root, "cache").apply { mkdirs() }
        File(dir, "extras.json").writeText("[\"not\", \"an object\"]")
        val store = FileCacheStore(dir)
        assertTrue(store.load("extras").isEmpty())
        // And the next lookup still gets remembered.
        store.put("extras", "k", "1")
        store.flush()
        assertEquals("1", FileCacheStore(dir).load("extras")["k"])
    }

    @Test
    fun `nothing is read until something asks`() {
        // THE SHELF IS READ LAZILY. These caches are built while Android's
        // startForeground() five seconds are running, and a file read in there
        // is what killed the app before. Constructing must touch no disk.
        val dir = File(temp.root, "cache")
        FileCacheStore(dir)
        assertFalse(dir.exists())
    }
}
