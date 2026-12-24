package com.musicd.sharecard.api

import com.musicd.sharecard.Log
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response

/**
 * Who may change something.
 *
 * Reading the card, the rooms and the art is open to the whole LAN, and so is
 * posting a card to a webhook that is already set up. Changing configuration is
 * not: it needs the PIN, because a webhook URL is a credential.
 *
 * A request from loopback needs no PIN. It comes from the app's own page on the
 * device, and standing in front of it is a stronger claim than a PIN.
 */
class Access(private val pin: () -> String) {

    fun mayConfigure(request: Request): Boolean {
        if (isLoopback(request.remoteAddress)) return true
        val supplied = request.param("pin")?.trim().orEmpty()
        val expected = pin().trim()
        if (supplied.isEmpty() || expected.isEmpty()) return false
        return constantTimeEquals(supplied, expected)
    }

    /** Makes the [change] if this request may, and asks for the PIN if not. */
    internal inline fun guard(request: Request, change: () -> Response): Response =
        if (mayConfigure(request)) change() else refused(request)

    internal fun refused(request: Request): Response {
        val asked = "${request.method} ${request.path} from ${request.remoteAddress}"
        Log.w(API_TAG, "refused $asked: no PIN, or the wrong one")
        return Json.error(401, "Enter the PIN shown on the device running Share Card.")
    }

    /**
     * The request came from this device. [Request.remoteAddress] is the socket's,
     * never a header's, which any client could set.
     */
    internal fun isLoopback(address: String): Boolean =
        address == "127.0.0.1" || address == "::1" || address == "0:0:0:0:0:0:0:1" ||
            address.startsWith("127.")

    /** Compared without an early exit, so timing says nothing about the PIN. */
    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var differences = 0
        for (i in a.indices) differences = differences or (a[i].code xor b[i].code)
        return differences == 0
    }
}
