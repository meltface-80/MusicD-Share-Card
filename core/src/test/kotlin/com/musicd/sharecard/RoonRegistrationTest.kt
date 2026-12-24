package com.musicd.sharecard

import com.musicd.sharecard.roon.MooSocket
import com.musicd.sharecard.roon.RoonClient
import com.musicd.sharecard.roon.RoonStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * Pairing with a Roon Core that nobody has approved yet.
 *
 * Roon does not answer `register` until somebody presses Enable, which may take a day.
 * Registering again meanwhile puts another copy of the app in Roon's list, so the wait
 * must have no deadline and Refresh must not start over.
 *
 * The Core here is a fake that answers `info` and then waits. The deadline of an
 * ordinary call is shortened to [DEADLINE], so that a test can outlast it.
 */
class RoonRegistrationTest {

    private fun waitUntil(millis: Long, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + millis
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(50)
        }
        return condition()
    }

    @Test
    fun `a Core that has not approved the extension is asked exactly once`() {
        val core = FakeCore()
        val server = core.serve()
        val client = RoonClient(
            MemoryTokens(server.hostName to server.port), roonExtension(), callTimeoutMs = DEADLINE
        )
        try {
            client.start()
            assertTrue("the extension never registered at all", core.sawRegister.await(10, TimeUnit.SECONDS))

            // Long enough for a registration with a deadline to be sent again.
            Thread.sleep(DEADLINE * 8)

            assertEquals(
                "Roon was asked to register ${core.registers.size} times: ${core.registers}",
                1, core.registers.size
            )
            assertEquals("the socket was reopened", 1, core.connections.get())
            assertEquals(RoonStage.AWAITING_APPROVAL, client.status.stage)
        } finally {
            client.stop()
            core.hangUp()
            server.shutdown()
        }
    }

    @Test
    fun `approval arriving long after the deadline still pairs`() {
        val core = FakeCore()
        val server = core.serve()
        val store = MemoryTokens(server.hostName to server.port)
        val client = RoonClient(store, roonExtension(), callTimeoutMs = DEADLINE)
        try {
            client.start()
            assertTrue("the extension never registered at all", core.sawRegister.await(10, TimeUnit.SECONDS))

            // Approved well after the deadline, which is what usually happens.
            Thread.sleep(DEADLINE * 4)
            assertTrue("the approval went nowhere — that conversation is over", core.approve())

            assertTrue(
                "still ${client.status.stage}: ${client.status.detail}",
                waitUntil(5_000) { client.status.stage == RoonStage.PAIRED }
            )
            // The token is what lets the app pair by itself the next time.
            assertEquals(FakeCore.TOKEN, store.tokens[FakeCore.ID])
        } finally {
            client.stop()
            core.hangUp()
            server.shutdown()
        }
    }

    @Test
    fun `pressing refresh while waiting to be enabled does not register again`() {
        // Somebody waiting for the extension to appear presses it more than once.
        val core = FakeCore()
        val server = core.serve()
        val client = RoonClient(
            MemoryTokens(server.hostName to server.port), roonExtension(), callTimeoutMs = DEADLINE
        )
        try {
            client.start()
            assertTrue("the extension never registered at all", core.sawRegister.await(10, TimeUnit.SECONDS))

            repeat(4) {
                client.rediscover()
                Thread.sleep(250)
            }

            assertEquals(
                "Refresh threw away a healthy connection and went looking again",
                RoonStage.AWAITING_APPROVAL, client.status.stage
            )
            assertEquals(
                "four presses of Refresh made ${core.registers.size} entries in Roon: ${core.registers}",
                1, core.registers.size
            )
            assertEquals("the socket was reopened", 1, core.connections.get())

            // The first registration is still the one that gets approved.
            assertTrue("the approval went nowhere", core.approve())
            assertTrue(
                "still ${client.status.stage}: ${client.status.detail}",
                waitUntil(5_000) { client.status.stage == RoonStage.PAIRED }
            )
        } finally {
            client.stop()
            core.hangUp()
            server.shutdown()
        }
    }

    @Test
    fun `the shipped call deadline is only a backstop`() {
        // The tests shorten it and the app must not.
        assertEquals(90_000L, MooSocket.DEFAULT_CALL_TIMEOUT_MS)
    }

    private companion object {

        const val DEADLINE = 400L
    }
}
