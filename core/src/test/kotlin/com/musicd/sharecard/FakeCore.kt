package com.musicd.sharecard

import com.musicd.sharecard.roon.Moo
import com.musicd.sharecard.roon.RoonClient
import com.musicd.sharecard.roon.RoonServices
import com.musicd.sharecard.roon.TokenStore
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * A Roon Core that answers `info` and leaves `register` until [approve]. With [remembers] it
 * knows the extension from before, and takes that many milliseconds to say so.
 */
internal class FakeCore(private val remembers: Long? = null) : WebSocketListener() {

    val connections = AtomicInteger(0)

    /** Kept so that [hangUp] can close them: the server does not shut down before. */
    private val open = CopyOnWriteArrayList<WebSocket>()

    /** One entry for each `register`, which is one line in Roon's list. */
    val registers = CopyOnWriteArrayList<String>()

    val sawRegister = CountDownLatch(1)

    /** The conversation the approval belongs to: the first one. */
    private val firstRegistration = AtomicReference<Pair<WebSocket, String>?>(null)

    /** Every connection is accepted, so that a client which comes back is seen. */
    fun serve(): MockWebServer = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().withWebSocketUpgrade(this@FakeCore)
        }
        start()
    }

    override fun onOpen(webSocket: WebSocket, response: Response) {
        connections.incrementAndGet()
        open.add(webSocket)
    }

    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
        open.remove(webSocket)
    }

    fun hangUp() {
        for (ws in open) runCatching { ws.close(1000, "test over") }
        open.clear()
    }

    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
        val msg = Moo.parse(bytes.toByteArray()) ?: return
        if (msg.verb != Moo.VERB_REQUEST) return
        val id = msg.requestId.toIntOrNull() ?: return
        when {
            msg.service == RoonServices.REGISTRY && msg.name == "info" ->
                reply(webSocket, "Success", id, coreJson())

            msg.service == RoonServices.REGISTRY && msg.name == "register" -> {
                registers.add(msg.requestId)
                firstRegistration.compareAndSet(null, webSocket to msg.requestId)
                sawRegister.countDown()
                // Otherwise no answer until somebody presses Enable.
                if (remembers != null) {
                    Thread.sleep(remembers)
                    approve()
                }
            }

            msg.service == RoonServices.TRANSPORT && msg.name == "subscribe_zones" ->
                reply(webSocket, "Subscribed", id, JSONObject().put("zones", JSONArray().put(ZONE)))

            else -> reply(webSocket, "Success", id, null)
        }
    }

    /** What pressing Enable in Roon does. */
    fun approve(): Boolean {
        val (ws, id) = firstRegistration.get() ?: return false
        val body = coreJson().put("token", TOKEN)
        return reply(ws, "Registered", id.toInt(), body)
    }

    private fun coreJson() = JSONObject()
        .put("core_id", ID)
        .put("display_name", "Test Core")

    private fun reply(ws: WebSocket, name: String, id: Int, body: JSONObject?): Boolean {
        val bytes = Moo.encode(
            Moo.VERB_COMPLETE, name, id, body?.toString()?.toByteArray(Charsets.UTF_8)
        )
        return ws.send(bytes.toByteString(0, bytes.size))
    }

    companion object {
        const val ID = "core-1"
        const val TOKEN = "token-1"
        private val ZONE = JSONObject()
            .put("zone_id", "z1").put("display_name", "Study").put("state", "stopped")
            .put("outputs", JSONArray())
    }
}

/** What the app keeps about Roon, without a file. */
internal class MemoryTokens(private var core: Pair<String, Int>?) : TokenStore {
    val tokens = ConcurrentHashMap<String, String>()
    override fun tokenFor(coreId: String): String? = tokens[coreId]
    override fun saveToken(coreId: String, token: String) { tokens[coreId] = token }
    override fun lastCore(): Pair<String, Int>? = core
    override fun saveLastCore(host: String, port: Int) { core = host to port }
    override fun forgetLastCore() { core = null }
}

internal fun roonExtension() = RoonClient.ExtensionInfo(
    id = "com.musicd.sharecard",
    displayName = "MusicD Share Card",
    version = "0.0.0",
    publisher = "test",
    email = "test@example.com",
    website = "https://example.com"
)
