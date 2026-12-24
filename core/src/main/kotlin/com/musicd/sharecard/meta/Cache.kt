package com.musicd.sharecard.meta

import com.musicd.sharecard.Log
import com.musicd.sharecard.log.HttpTrace
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

/**
 * Serialises calls to one host and spaces them out. A host that allows so many in a while and
 * not one at a time takes a [burst] of them at once: never more than that many in as many
 * intervals.
 */
class RateGate(intervalMs: Long, paced: Boolean = PACED, private val burst: Int = 1) {
    private val whileMs = if (paced) intervalMs * burst else 0

    /** When the last [burst] of them were, the oldest first. */
    private val times = ArrayDeque<Long>()

    /** One at a time: the next one waits for this answer, and then the interval. */
    @Synchronized
    fun <T> run(body: () -> T): T {
        waitForTurn()
        try {
            return body()
        } finally {
            times[times.lastIndex] = System.currentTimeMillis()
        }
    }

    /** Only the starts are spaced out, for a host that counts how often it is asked. */
    fun <T> start(body: () -> T): T {
        synchronized(this) { waitForTurn() }
        return body()
    }

    private fun waitForTurn() {
        val first = if (times.size < burst) null else times.removeFirst()
        val wait = if (first == null) 0 else whileMs - (System.currentTimeMillis() - first)
        try {
            if (wait > 0) Thread.sleep(wait)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        times.addLast(System.currentTimeMillis())
    }

    private companion object {
        /** The tests ask a server on this machine, which needs no manners. */
        val PACED = System.getProperty("sharecard.unpaced") == null
    }
}

/**
 * Somewhere a cache can survive a restart.
 *
 * It only holds strings under a namespace and knows nothing about what is in them:
 * expiry, eviction and encoding belong to [TtlCache].
 */
interface CacheStore {

    fun load(namespace: String): Map<String, String>

    fun put(namespace: String, key: String, value: String)

    fun remove(namespace: String, key: String)

    companion object {
        /** Remembers nothing: for the tests, and for a host with no disk. */
        val NONE: CacheStore = object : CacheStore {
            override fun load(namespace: String): Map<String, String> = emptyMap()
            override fun put(namespace: String, key: String, value: String) {}
            override fun remove(namespace: String, key: String) {}
        }
    }
}

/**
 * A bounded cache whose entries expire. With [persist] it survives a restart as well;
 * what is large or must stay fresh, such as pictures and lists of recent reviews, is
 * kept without it.
 */
class TtlCache<K, V>(
    private val ttlMs: Long,
    private val max: Int,
    /** How the values are written down. Null keeps them in memory only. */
    private val persist: Persist<V>? = null
) {
    /**
     * One cache's shelf in the store, and how its values get on and off it.
     *
     * [encode] returns null for a value not worth keeping, and [decode] for one it
     * cannot read, such as one written by an older version.
     */
    class Persist<V>(
        val store: CacheStore,
        val namespace: String,
        val encode: (V) -> String?,
        val decode: (String) -> V?
    )

    private class Entry<V>(val value: V, val at: Long)

    private val map = object : LinkedHashMap<K, Entry<V>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Entry<V>>?): Boolean {
            if (size <= max) return false
            // Dropped from the file as well, or that would grow for ever.
            val p = persist
            if (p != null && eldest != null) {
                quietly { p.store.remove(p.namespace, eldest.key.toString()) }
            }
            return true
        }
    }

    @Volatile private var loaded = false

    /**
     * Reads the shelf back on first use, and not in the constructor: caches are built
     * while the Android service starts, which has to finish within a few seconds.
     */
    private fun loadOnce() {
        val p = persist ?: return
        if (loaded) return
        loaded = true
        quietly {
            val now = System.currentTimeMillis()
            for ((key, text) in p.store.load(p.namespace)) {
                val split = text.indexOf('|')
                if (split <= 0) continue
                val at = text.substring(0, split).toLongOrNull() ?: continue
                if (now - at > ttlMs) continue
                @Suppress("UNCHECKED_CAST")
                p.decode(text.substring(split + 1))?.let { map[key as K] = Entry(it, at) }
            }
        }
    }

    @Synchronized
    fun peek(key: K): V? {
        loadOnce()
        val e = map[key] ?: return null
        if (System.currentTimeMillis() - e.at > ttlMs) {
            map.remove(key)
            persist?.let { p -> quietly { p.store.remove(p.namespace, key.toString()) } }
            return null
        }
        return e.value
    }

    @Synchronized
    fun put(key: K, value: V) {
        loadOnce()
        val at = System.currentTimeMillis()
        map[key] = Entry(value, at)
        persist?.let { p ->
            quietly { p.encode(value)?.let { p.store.put(p.namespace, key.toString(), "$at|$it") } }
        }
    }

    /**
     * Not locked around [compute]: a lookup can take seconds, and holding the lock would
     * stall every other request. Doing one twice is cheaper than that.
     */
    fun get(key: K, compute: () -> V): V {
        peek(key)?.let { return it }
        val value = compute()
        put(key, value)
        return value
    }

    @Synchronized
    fun clear() = map.clear()

    /** How many entries are held, for a test that needs to see the shelf. */
    @Synchronized
    fun size(): Int {
        loadOnce()
        return map.size
    }
}

/**
 * Runs something whose failure must not reach the caller: a cache may never break a
 * lookup, whatever is wrong with the disk. Throwable and not Exception, because a class
 * that fails to load throws an Error.
 */
private inline fun quietly(body: () -> Unit) {
    try {
        body()
    } catch (t: Throwable) {
        Log.d("Cache", "cache step skipped: $t")
    }
}

/** okhttp tuned for the metadata hosts: short timeouts, nothing held open. */
fun metadataHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(6, TimeUnit.SECONDS)
    .readTimeout(12, TimeUnit.SECONDS)
    .callTimeout(20, TimeUnit.SECONDS)
    .addInterceptor(HttpTrace("Web"))
    .build()
