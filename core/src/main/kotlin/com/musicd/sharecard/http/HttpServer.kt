package com.musicd.sharecard.http

import com.musicd.sharecard.Log
import java.io.BufferedOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport

/**
 * A small HTTP/1.1 server. It serves the card to the app's own WebView and to any
 * browser in the house.
 *
 * It answers the whole network and checks nobody itself. Deciding who may change
 * something is the handler's job, and every route that writes needs a gate there.
 */
class HttpServer(
    private val handler: Handler,
    /** 0 asks the OS for a free port. */
    requestedPort: Int = 0,
    /** [ANY] to answer the network, [LOOPBACK] for this device only. */
    bindAddress: String = ANY
) {

    fun interface Handler {
        fun handle(request: Request): Response
    }

    private val server = bind(requestedPort, bindAddress)

    private val running = AtomicBoolean(false)
    private val threadSeq = AtomicInteger(0)

    private val workers = ThreadPoolExecutor(
        2, 24, 60L, TimeUnit.SECONDS, SynchronousQueue(),
        { r -> Thread(r, "http-${threadSeq.incrementAndGet()}").apply { isDaemon = true } },
        ThreadPoolExecutor.CallerRunsPolicy()
    )

    private val acceptor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "http-accept").apply { isDaemon = true }
    }

    /** The port actually bound, which may not be the one asked for. */
    val port: Int get() = server.localPort

    /**
     * Always loopback, whatever this is bound to: the app's own WebView loads it,
     * and must not depend on the device having an address.
     */
    val rootUrl: String get() = "http://$LOOPBACK:$port"

    fun start() {
        if (!running.compareAndSet(false, true)) return
        acceptor.execute {
            Log.i(TAG, "listening on $rootUrl")
            while (running.get()) {
                val client = try {
                    server.accept()
                } catch (e: IOException) {
                    if (!running.get()) return@execute
                    Log.w(TAG, "accept failed: ${e.message}")
                    // A socket that has died fails at once, every time.
                    LockSupport.parkNanos(ACCEPT_AGAIN_NS)
                    continue
                }
                workers.execute { serve(client) }
            }
        }
    }

    /**
     * Closes the listening socket and lets requests in flight finish.
     *
     * shutdown() and not shutdownNow() for the workers: this may be called from
     * one of them, and interrupting it would break whatever it does next.
     */
    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { server.close() }
        workers.shutdown()
        acceptor.shutdownNow()
    }

    /** Answers one connection, which is kept open between requests. */
    private fun serve(client: Socket) {
        try {
            client.soTimeout = READ_TIMEOUT_MS
            client.tcpNoDelay = true
            val remote = client.inetAddress?.hostAddress ?: ""
            val input = client.getInputStream().buffered()
            val output = BufferedOutputStream(client.getOutputStream())

            while (running.get()) {
                val request = try {
                    HttpWire.readRequest(input, remote)
                } catch (expected: SocketTimeoutException) {
                    return
                } catch (e: HttpWire.HttpError) {
                    HttpWire.write(output, Response.text(e.status, e.message ?: "Bad request"), false)
                    output.flush()
                    return
                } ?: return

                HttpWire.write(output, answer(request), request.method == "HEAD")
                output.flush()
                if (!request.keepAlive) return
            }
        } catch (e: IOException) {
            Log.d(TAG, "connection ended: ${e.message}")
        } finally {
            runCatching { client.close() }
        }
    }

    /**
     * Catches Throwable, because a class that fails to initialise is an Error. Let
     * through, it would end this thread and the app with it.
     */
    private fun answer(request: Request): Response {
        val started = System.nanoTime()
        val response = handled(request)
        val took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        Log.d(
            TAG, "${request.method} ${request.path}${asked(request)} from ${request.remoteAddress} -> " +
                "${response.status}, ${response.body.size} bytes in $took ms"
        )
        return response
    }

    private fun asked(request: Request): String =
        if (request.query.isEmpty()) "" else request.query.entries.joinToString("&", "?") { "${it.key}=${it.value}" }

    private fun handled(request: Request): Response = try {
        handler.handle(request)
    } catch (e: Throwable) {
        Log.w(TAG, "handler threw for ${request.path}: ${e.message}", e)
        Response.json(500, """{"error":${HttpWire.quote(e.message ?: "Internal error")}}""")
    }

    companion object {
        private const val TAG = "Http"

        const val LOOPBACK = "127.0.0.1"

        /** Every interface, so the network can reach it. */
        const val ANY = "0.0.0.0"

        private const val READ_TIMEOUT_MS = 30_000

        private const val ACCEPT_AGAIN_NS = 250_000_000L

        /** How long to keep trying for the port we asked for. */
        private const val BIND_TRIES = 20
        private const val BIND_WAIT_MS = 25L

        /**
         * Binds [port], insisting briefly: for a few milliseconds after a socket on
         * it closes the kernel can still refuse, and a page already open would be
         * left talking to the old one. If the port is really taken, any free one is
         * better than an app that does not start.
         */
        private fun bind(port: Int, address: String): ServerSocket {
            val addr = InetAddress.getByName(address)
            if (port == 0) return open(0, addr)
            var last: IOException? = null
            repeat(BIND_TRIES) {
                try {
                    return open(port, addr)
                } catch (e: IOException) {
                    last = e
                    try {
                        Thread.sleep(BIND_WAIT_MS)
                    } catch (interrupted: InterruptedException) {
                        // Kept for whoever owns this thread, without giving up.
                        Thread.currentThread().interrupt()
                    }
                }
            }
            Log.w(TAG, "port $port would not bind (${last?.message}); asking the OS for another")
            return open(0, addr)
        }

        /** The three-argument constructor binds before SO_REUSEADDR can be set. */
        private fun open(port: Int, addr: InetAddress): ServerSocket =
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(addr, port), 64)
            }
    }
}
