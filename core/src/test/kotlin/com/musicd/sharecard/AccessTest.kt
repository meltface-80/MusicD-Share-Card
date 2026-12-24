package com.musicd.sharecard

import com.musicd.sharecard.api.Access
import com.musicd.sharecard.http.Request
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who may change something: the device itself, and another one that knows the PIN. */
class AccessTest {

    private val access = Access(pin = { "123456" })

    private fun request(from: String, pin: String? = null) = Request(
        "POST", "/api/settings",
        if (pin != null) mapOf("pin" to pin) else emptyMap(),
        emptyMap(), ByteArray(0), false, from
    )

    @Test
    fun `the device itself needs no PIN`() {
        assertTrue(access.mayConfigure(request(ON_DEVICE)))
        assertTrue(access.mayConfigure(request("::1")))
    }

    @Test
    fun `another device needs the right PIN`() {
        assertFalse(access.mayConfigure(request(ON_LAN)))
        for (wrong in listOf("", "000000", "12345", "1234567")) {
            assertFalse(wrong, access.mayConfigure(request(ON_LAN, wrong)))
        }
        assertTrue(access.mayConfigure(request(ON_LAN, "123456")))
    }

    @Test
    fun `having no PIN does not open the gate`() {
        val none = Access(pin = { "" })
        assertFalse(none.mayConfigure(request(ON_LAN, "")))
        assertFalse(none.mayConfigure(request(ON_LAN, "000000")))
    }
}
