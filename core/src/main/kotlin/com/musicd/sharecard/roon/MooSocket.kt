package com.musicd.sharecard.roon

import com.musicd.sharecard.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * One session with a Core, over a WebSocket to `ws://<core>:<port>/api`.
 *
 * Handlers are kept per request id and dropped on COMPLETE, because a subscription goes
 * on answering under the id it began with. [call] blocks with a deadline, so that a
 * Core that hangs fails one request and not the app.
 */
class MooSocket(
    private val http: OkHttpClient,
    private val url: String,
    private val events: Events,
    /** How long [call] waits. Only a test passes another. */
    private val callTimeoutMs: Long = DEFAULT_CALL_TIMEOUT_MS
) {

    interface Events {
        fun onOpen()
        /** The socket is gone, and this object is not used again. */
        fun onClosed(reason: String)
        /**
         * A request the Core made of this app, other than ping. Returns the answer, or
         * null for a service that is not provided, which is then refused.
         */
        fun onCoreRequest(msg: Moo.Message): ExtensionServices.Reply? = null
    }

    /** Thrown when the Core does not answer, or answers with a failure name. */
    class MooException(message: String, val roonName: String? = null) : IOException(message)

    companion object {
        private const val TAG = "Moo"

        /**
         * Long, because it is there for a Core that hangs and must not break one that is
         * only slow. `register` waits for a person and is therefore never a [call].
         */
        const val DEFAULT_CALL_TIMEOUT_MS = 90_000L
    }

    private val nextRequestId = AtomicInteger(0)
    private val handlers = ConcurrentHashMap<String, (Moo.Message?) -> Unit>()
    private val socket = AtomicReference<WebSocket?>(null)
    private val dead = AtomicBoolean(false)

    val isOpen: Boolean get() = socket.get() != null && !dead.get()

    fun connect() {
        val request = Request.Builder().url(url).build()
        socket.set(http.newWebSocket(request, Listener()))
    }

    fun close(reason: String = "closing") {
        if (dead.getAndSet(true)) return
        try {
            socket.getAndSet(null)?.close(1000, reason)
        } catch (e: Exception) {
            Log.d(TAG, "close failed: ${e.message}")
        }
        failAllPending()
    }

    // ------------------------------------------------------------------ send

    /**
     * Sends a request and returns its id. [onReply] gets every answer to it, and null
     * when the socket dies, so that a caller who is waiting always wakes up.
     */
    fun send(
        service: String,
        method: String,
        body: JSONObject? = null,
        onReply: ((Moo.Message?) -> Unit)? = null
    ): Int {
        val ws = socket.get() ?: throw MooException("Not connected to a Roon Core")
        val id = nextRequestId.getAndIncrement()
        if (onReply != null) handlers[id.toString()] = onReply
        val payload = Moo.encode(
            Moo.VERB_REQUEST,
            "$service/$method",
            id,
            body?.toString()?.toByteArray(Charsets.UTF_8)
        )
        Log.d(TAG, "-> $service/$method id=$id ${body?.toString()?.take(200) ?: ""}")
        if (!ws.send(payload.toByteString(0, payload.size))) {
            handlers.remove(id.toString())
            throw MooException("Could not queue $service/$method — the socket is closing")
        }
        return id
    }

    /**
     * Sends a request and blocks until the first answer. [expect] is the result that
     * means success; any other throws with Roon's own name for it. Null accepts all.
     */
    fun call(
        service: String,
        method: String,
        body: JSONObject? = null,
        expect: String? = "Success"
    ): Moo.Message {
        val latch = CountDownLatch(1)
        val reply = AtomicReference<Moo.Message?>(null)
        send(service, method, body) { msg ->
            if (reply.compareAndSet(null, msg)) latch.countDown()
        }
        if (!latch.await(callTimeoutMs, TimeUnit.MILLISECONDS)) {
            throw MooException("Roon did not answer $service/$method in time")
        }
        val msg = reply.get() ?: throw MooException("Lost the connection during $service/$method")
        if (expect != null && msg.name != expect) {
            throw MooException(
                "Roon answered ${msg.name} to $service/$method" +
                    (msg.bodyText?.let { ": ${it.take(300)}" } ?: ""),
                msg.name
            )
        }
        return msg
    }

    /** Drops the handler of a request, after unsubscribing. */
    fun forget(requestId: Int) {
        handlers.remove(requestId.toString())
    }

    // --------------------------------------------------------------- receive

    private fun handle(msg: Moo.Message) {
        if (msg.verb == Moo.VERB_REQUEST) {
            // The Core disconnects an extension that does not answer a ping.
            if (msg.service == RoonServices.PING && msg.name == "ping") {
                reply(Moo.VERB_COMPLETE, "Success", msg.requestId)
            } else {
                val answer = try {
                    events.onCoreRequest(msg)
                } catch (e: Exception) {
                    Log.w(TAG, "${msg.service}/${msg.name} threw: ${e.message}", e)
                    null
                }
                if (answer == null) {
                    reply(Moo.VERB_COMPLETE, "InvalidRequest", msg.requestId)
                } else {
                    reply(answer.verb, answer.name, msg.requestId, answer.body)
                }
            }
            return
        }

        val handler = handlers[msg.requestId]
        if (handler == null) {
            Log.d(TAG, "unmatched ${msg.verb} ${msg.name} id=${msg.requestId}")
            return
        }
        if (msg.verb == Moo.VERB_COMPLETE) handlers.remove(msg.requestId)
        try {
            handler(msg)
        } catch (e: Exception) {
            Log.w(TAG, "handler for ${msg.name} threw: ${e.message}", e)
        }
    }

    /** A further answer to a request the Core made, for a subscription it holds. */
    fun push(requestId: String, name: String, body: JSONObject?) {
        reply(Moo.VERB_CONTINUE, name, requestId, body)
    }

    private fun reply(verb: String, name: String, requestId: String, body: JSONObject? = null) {
        val ws = socket.get() ?: return
        val id = requestId.toIntOrNull() ?: return
        val payload = Moo.encode(verb, name, id, body?.toString()?.toByteArray(Charsets.UTF_8))
        try {
            ws.send(payload.toByteString(0, payload.size))
        } catch (e: Exception) {
            Log.d(TAG, "reply failed: ${e.message}")
        }
    }

    /** Wakes every caller who is waiting, instead of leaving them to the deadline. */
    private fun failAllPending() {
        val snapshot = handlers.keys.toList()
        for (key in snapshot) {
            val h = handlers.remove(key) ?: continue
            try {
                h(null)
            } catch (e: Exception) {
                Log.d(TAG, "pending wake threw: ${e.message}")
            }
        }
    }

    private inner class Listener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (socket.get() !== webSocket) return
            Log.i(TAG, "connected to $url")
            events.onOpen()
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (socket.get() !== webSocket) return
            Moo.parse(bytes.toByteArray())?.let(::handle)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (socket.get() !== webSocket) return
            Moo.parse(text.toByteArray(Charsets.UTF_8))?.let(::handle)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (socket.get() !== webSocket && !dead.get()) return
            Log.w(TAG, "socket failure: ${t.message}")
            terminate(t.message ?: "connection failed")
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            terminate(reason.ifEmpty { "disconnected" })
        }

        private fun terminate(reason: String) {
            if (dead.getAndSet(true)) return
            socket.set(null)
            failAllPending()
            events.onClosed(reason)
        }
    }
}

/** The names of Roon's services. */
object RoonServices {
    const val REGISTRY = "com.roonlabs.registry:1"
    const val TRANSPORT = "com.roonlabs.transport:2"
    const val BROWSE = "com.roonlabs.browse:1"
    const val IMAGE = "com.roonlabs.image:1"
    const val PING = "com.roonlabs.ping:1"

    /** These two are provided by this app: see [ExtensionServices]. */
    const val STATUS = "com.roonlabs.status:1"
    const val SETTINGS = "com.roonlabs.settings:1"
}
