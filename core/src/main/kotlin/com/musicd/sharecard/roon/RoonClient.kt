package com.musicd.sharecard.roon

import com.musicd.sharecard.Log
import com.musicd.sharecard.str
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * The connection to a Roon Core: finds it, pairs with it, keeps the session alive and
 * holds the zones it reports.
 *
 *   discover -> ws://host:port/api -> registry:1/info -> registry:1/register
 *   -> (the user enables the extension in Roon, once) -> "Registered" + token
 *   -> transport:2/subscribe_zones
 *
 * Finding a Core, connecting and registering happen on one thread, "roon-net".
 */
class RoonClient(
    private val store: TokenStore,
    private val extension: ExtensionInfo,
    /** Held while discovery runs. */
    private val multicastLock: MulticastLock = MulticastLock.NONE,
    /** Only a test passes another. */
    private val callTimeoutMs: Long = MooSocket.DEFAULT_CALL_TIMEOUT_MS
) {

    /** How the extension introduces itself in Roon → Settings → Extensions. */
    data class ExtensionInfo(
        val id: String,
        val displayName: String,
        val version: String,
        val publisher: String,
        val email: String,
        val website: String
    )

    /** Android drops the replies to a discovery unless a lock like this is held. */
    interface MulticastLock {
        fun acquire()
        fun release()

        companion object {
            val NONE = object : MulticastLock {
                override fun acquire() {}
                override fun release() {}
            }
        }
    }

    private val http = OkHttpClient.Builder()
        .pingInterval(10, TimeUnit.SECONDS)
        // No read timeout: the socket is silent for as long as nothing changes.
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .connectTimeout(6, TimeUnit.SECONDS)
        .build()

    private val net = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "roon-net").apply { isDaemon = true }
    }

    private val running = AtomicBoolean(false)
    private val socket = AtomicReference<MooSocket?>(null)
    private val zoneStore = ZoneStore()
    private val services = ExtensionServices()

    @Volatile private var backoffMs = BACKOFF_START_MS
    @Volatile private var host: String? = null
    @Volatile private var port: Int = 0
    @Volatile private var coreId: String? = null
    @Volatile private var coreName: String? = null

    @Volatile
    var status: RoonStatus = RoonStatus(RoonStage.IDLE)
        private set

    val isPaired: Boolean
        get() = status.stage == RoonStage.PAIRED && socket.get()?.isOpen == true

    val coreHost: String? get() = host

    /** Whether rooms may still come without anybody doing anything about it. */
    private val roomsAreComing: Boolean
        get() = zones().isEmpty() && when (status.stage) {
            RoonStage.DISCOVERING, RoonStage.CONNECTING, RoonStage.PAIRED -> true
            RoonStage.AWAITING_APPROVAL -> coreId?.let(store::tokenFor) != null
            else -> false
        }

    val knowsACore: Boolean get() = store.lastCore() != null

    /** Gives a Core that is being looked for or connected to a moment to say which rooms it has. */
    fun awaitRooms(ms: Long) {
        val until = System.currentTimeMillis() + ms
        // The search it was just asked for may not have begun, and it is over when this has run.
        runCatching { net.submit {}.get(ms, TimeUnit.MILLISECONDS) }
        while (roomsAreComing && System.currentTimeMillis() < until) Thread.sleep(ROOMS_CHECK_MS)
    }

    fun zones(): List<Zone> = zoneStore.all()

    fun zone(id: String?): Zone? = zoneStore.byId(id)

    /** The live socket, for [RoonBrowse]. Null until this app is paired. */
    fun browseSocket(): MooSocket? = socket.get()?.takeIf { it.isOpen && isPaired }

    /**
     * Album art from the Core's image service, which is plain HTTP on the same host and
     * port. 800px is the size the card draws its cover at.
     */
    fun imageUrl(imageKey: String, size: Int = 800): String? {
        val h = host ?: return null
        if (port <= 0) return null
        return "http://$h:$port/api/image/$imageKey" +
            "?scale=fit&width=$size&height=$size&format=image/jpeg"
    }

    // ---------------------------------------------------------------- control

    fun start() {
        if (!running.compareAndSet(false, true)) return
        onNet { connectOrDiscover() }
    }

    fun stop() {
        running.set(false)
        socket.getAndSet(null)?.close("stopping")
        net.shutdownNow()
    }

    /**
     * Forgets the saved address and looks again, for Refresh.
     *
     * It does nothing while a socket is open. Registering again on a new socket puts
     * another copy of this extension in Roon's list, and the page asks for a refresh
     * just when the first one is waiting to be enabled. Once paired there is nothing to
     * refresh, because the zones arrive by themselves.
     */
    fun rediscover() = onNet {
        if (socket.get()?.isOpen == true) {
            Log.i(TAG, "refresh ignored: still connected (${status.stage})")
            return@onNet
        }
        store.forgetLastCore()
        host = null
        port = 0
        socket.getAndSet(null)?.close("rediscover")
        backoffMs = BACKOFF_START_MS
        connectOrDiscover()
    }

    /** Connects to an address entered by hand, for a network that drops discovery. */
    fun connectTo(hostName: String, portNumber: Int) = onNet {
        socket.getAndSet(null)?.close("manual reconnect")
        host = hostName
        port = portNumber
        store.saveLastCore(hostName, portNumber)
        backoffMs = BACKOFF_START_MS
        openSocket(hostName, portNumber)
    }

    /** Runs [body] on the network thread, unless this has been stopped. */
    private fun onNet(body: () -> Unit) {
        if (!running.get()) return
        runCatching { net.execute(body) }
    }

    private fun publish(next: RoonStatus) {
        status = next
        Log.i(TAG, next.stage.name + ": " + (next.detail ?: ""))
        // Roon shows this line beside the extension's name on its own screen.
        val pushes = services.setStatus(
            next.detail ?: next.stage.name, next.stage == RoonStage.ERROR
        )
        if (pushes.isNotEmpty()) {
            val ws = socket.get()
            for (push in pushes) runCatching { ws?.push(push.requestId, push.name, push.body) }
        }
    }

    private fun connectOrDiscover() {
        if (!running.get()) return
        val saved = store.lastCore()
        if (saved != null && saved.second > 0) {
            host = saved.first
            port = saved.second
            openSocket(saved.first, saved.second)
            return
        }
        discover()
    }

    private fun discover() {
        if (!running.get()) return
        publish(RoonStatus(RoonStage.DISCOVERING, detail = "Looking for a Roon Core"))
        multicastLock.acquire()
        val core = try {
            Sood.discover(DISCOVERY_MS)
        } catch (e: Exception) {
            Log.w(TAG, "discovery failed", e)
            null
        } finally {
            multicastLock.release()
        }
        if (core != null) {
            host = core.host
            port = core.port
            coreName = core.displayName
            store.saveLastCore(core.host, core.port)
            openSocket(core.host, core.port)
        } else if (running.get()) {
            // It stops here and does not look again by itself: on a device that is
            // never switched off, that would sweep the network for ever. Refresh asks
            // for another look.
            publish(
                RoonStatus(
                    RoonStage.ABSENT,
                    detail = "No Roon Core on this network. Press refresh to look again."
                )
            )
        }
    }

    private fun openSocket(h: String, p: Int) {
        if (!running.get()) return
        publish(RoonStatus(RoonStage.CONNECTING, coreId, coreName, "Connecting to $h:$p"))
        val ws = MooSocket(http, "ws://$h:$p/api", SocketEvents(), callTimeoutMs)
        socket.set(ws)
        ws.connect()
    }

    private fun scheduleReconnect() {
        if (!running.get()) return
        val delay = backoffMs
        backoffMs = (backoffMs * 2).coerceAtMost(BACKOFF_MAX_MS)
        net.schedule({
            if (!running.get()) return@schedule
            val h = host
            if (h != null && port > 0) openSocket(h, port) else connectOrDiscover()
        }, delay, TimeUnit.MILLISECONDS)
    }

    private inner class SocketEvents : MooSocket.Events {
        override fun onOpen() {
            onNet { register() }
        }

        override fun onCoreRequest(msg: Moo.Message): ExtensionServices.Reply? {
            val body = msg.bodyText?.takeIf { it.isNotBlank() }
                ?.let { runCatching { JSONObject(it) }.getOrNull() }
            val service = msg.service ?: return null
            val outcome = services.onRequest(service, msg.name, msg.requestId, body) ?: return null
            if (outcome.pushes.isNotEmpty()) {
                val ws = socket.get()
                for (push in outcome.pushes) runCatching { ws?.push(push.requestId, push.name, push.body) }
            }
            return outcome.reply
        }

        override fun onClosed(reason: String) {
            onNet {
                // The subscriptions the Core held were on that socket.
                services.onDisconnected()
                zoneStore.clear()
                publish(RoonStatus(RoonStage.ERROR, coreId, coreName, "Lost the connection: $reason"))
                scheduleReconnect()
            }
        }
    }

    /**
     * Introduces the extension, and does not wait for the answer.
     *
     * On a first run Roon answers only when somebody has enabled the extension in its
     * settings, which may be a day later, so nothing may put a deadline on it. The
     * handler stays with the socket until then.
     */
    private fun register() {
        val ws = socket.get() ?: return
        backoffMs = BACKOFF_START_MS
        try {
            // Unlike `register`, this one is answered at once.
            val info = ws.call(RoonServices.REGISTRY, "info", expect = null)
            info.bodyText?.let { JSONObject(it) }?.let { body ->
                coreId = body.str("core_id").takeIf { it.isNotEmpty() } ?: coreId
                coreName = body.str("display_name").takeIf { it.isNotEmpty() } ?: coreName
            }

            val token = coreId?.let { store.tokenFor(it) }
            publish(
                RoonStatus(
                    RoonStage.AWAITING_APPROVAL, coreId, coreName,
                    if (token != null) "Reconnecting to ${coreName ?: "Roon"}"
                    else "Enable \u201C${extension.displayName}\u201D in Roon " +
                        "\u2192 Settings \u2192 Extensions"
                )
            )

            ws.send(RoonServices.REGISTRY, "register", RoonRegistration.body(extension, token)) { msg ->
                when {
                    msg == null -> Unit
                    msg.name == "Registered" -> onRegistered(msg)
                    else -> {
                        // A refusal is not silence. Trying again would only put
                        // another entry in Roon's list, so say it and stop.
                        val detail = msg.bodyText?.take(200).orEmpty()
                        Log.w(TAG, "Roon refused the registration: ${msg.name} $detail")
                        publish(
                            RoonStatus(
                                RoonStage.ERROR, coreId, coreName,
                                "Roon refused this extension (${msg.name})."
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            // The socket is in trouble; a slow user cannot lead here.
            Log.w(TAG, "could not introduce the extension: ${e.message}")
            publish(RoonStatus(RoonStage.ERROR, coreId, coreName, e.message ?: "Registration failed"))
            if (socket.get()?.isOpen == true) {
                socket.getAndSet(null)?.close("registration failed")
            }
        }
    }

    /** Roon said yes. The token is kept so that it is only asked once. */
    private fun onRegistered(msg: Moo.Message) {
        val body = msg.bodyText?.let { runCatching { JSONObject(it) }.getOrNull() }
        val id = body?.str("core_id")?.takeIf { it.isNotEmpty() } ?: coreId
        coreId = id
        coreName = body?.str("display_name")?.takeIf { it.isNotEmpty() } ?: coreName
        body?.str("token")?.takeIf { it.isNotEmpty() }?.let { token ->
            if (id != null) store.saveToken(id, token)
        }
        subscribeZones()
        publish(RoonStatus(RoonStage.PAIRED, coreId, coreName, "Paired with ${coreName ?: "Roon"}"))
    }

    private fun subscribeZones() {
        val ws = socket.get() ?: return
        ws.send(
            RoonServices.TRANSPORT, "subscribe_zones", JSONObject().put("subscription_key", 0)
        ) { msg ->
            val json = msg?.bodyText?.let { JSONObject(it) } ?: return@send
            when (msg.name) {
                "Subscribed" -> zoneStore.applySubscribed(json)
                "Changed" -> zoneStore.applyChanged(json)
                "Unsubscribed" -> zoneStore.clear()
            }
        }
    }

    private companion object {
        const val TAG = "Roon"
        const val DISCOVERY_MS = 8_000L
        const val ROOMS_CHECK_MS = 50L
        const val BACKOFF_START_MS = 1_000L
        const val BACKOFF_MAX_MS = 30_000L
    }
}
