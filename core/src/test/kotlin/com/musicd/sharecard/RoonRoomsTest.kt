package com.musicd.sharecard

import com.musicd.sharecard.roon.RoonClient
import com.musicd.sharecard.roon.RoonSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/** Roon sends its rooms once it is connected, so a look at the house gives it a moment for that. */
class RoonRoomsTest {

    /** Runs [body] against [core], which was connected to before if it has a token. */
    private fun with(core: FakeCore, token: Boolean, body: (RoonSource) -> Unit) {
        val server = core.serve()
        val kept = MemoryTokens(server.hostName to server.port)
        if (token) kept.saveToken(FakeCore.ID, FakeCore.TOKEN)
        val client = RoonClient(kept, roonExtension())
        try {
            client.start()
            body(RoonSource(client))
        } finally {
            client.stop()
            core.hangUp()
            server.shutdown()
        }
    }

    private fun millis(body: () -> Unit): Long {
        val from = System.nanoTime()
        body()
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - from)
    }

    @Test
    fun `the rooms of a Core used before are waited for`() = with(FakeCore(remembers = 400), token = true) { roon ->
        roon.askKnown()
        assertEquals(listOf("Study"), roon.zones().map { it.name })
        assertTrue("with its rooms known there is nothing to wait for", millis { roon.search(pressed = false) } < 200)
    }

    @Test
    fun `a Core that waits for somebody to press Enable is not waited for`() {
        val core = FakeCore()
        with(core, token = false) { roon ->
            assertTrue("the extension never registered", core.sawRegister.await(10, TimeUnit.SECONDS))
            assertTrue("it cannot answer by itself", millis { roon.askKnown() } < 700)
            assertTrue(millis { roon.search(pressed = false) } < 700)
        }
    }

    @Test
    fun `a house without Roon waits for nothing`() {
        val client = RoonClient(MemoryTokens(null), roonExtension())
        assertTrue(millis { RoonSource(client).askKnown() } < 200)
        client.stop()
        assertTrue("nor does an app that is closing", millis { RoonSource(client).search(pressed = false) } < 200)
    }
}
