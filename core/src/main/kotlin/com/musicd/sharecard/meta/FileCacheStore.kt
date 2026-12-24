package com.musicd.sharecard.meta

import com.musicd.sharecard.Log
import com.musicd.sharecard.strOrNull
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The metadata caches, one JSON file per namespace in a directory. A few hundred small
 * entries, read once and written whole, need no database.
 *
 * A put lands in memory and a background thread writes the file a few seconds later,
 * because it happens inside the request that is drawing somebody's card. The files are
 * read on first use and never in the constructor, which runs while the Android service
 * is starting. No route reads or writes any of this.
 */
open class FileCacheStore(private val dir: File) : CacheStore {

    private val lock = Any()

    /** namespace -> key -> value, as read and as being written. */
    private val held = HashMap<String, MutableMap<String, String>>()
    private val loaded = HashSet<String>()
    private val dirty = HashSet<String>()

    private val pending = AtomicBoolean(false)
    private val writer = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "sharecard-cache").apply { isDaemon = true }
    }

    override fun load(namespace: String): Map<String, String> = synchronized(lock) {
        entries(namespace).toMap()
    }

    override fun put(namespace: String, key: String, value: String) {
        synchronized(lock) {
            entries(namespace)[key] = value
            dirty += namespace
        }
        schedule()
    }

    override fun remove(namespace: String, key: String) {
        synchronized(lock) {
            if (entries(namespace).remove(key) == null) return
            dirty += namespace
        }
        schedule()
    }

    /** Write anything outstanding now. Called when the process is stopping. */
    fun flush() = writeDirty()

    private fun entries(namespace: String): MutableMap<String, String> {
        val map = held.getOrPut(namespace) { LinkedHashMap() }
        if (loaded.add(namespace)) {
            try {
                val file = fileFor(namespace)
                if (file.isFile) {
                    val json = JSONObject(file.readText())
                    for (key in json.keys()) {
                        json.strOrNull(key)?.let { map[key] = it }
                    }
                }
            } catch (t: Throwable) {
                // Starting empty costs a slow lookup per album. Failing would cost
                // the card.
                Log.w(TAG, "could not read the $namespace cache: $t")
                map.clear()
            }
        }
        return map
    }

    private fun schedule() {
        if (!pending.compareAndSet(false, true)) return
        try {
            writer.schedule({ writeDirty() }, WRITE_AFTER_MS, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            // Shutting down, so this one is simply not remembered.
            pending.set(false)
            Log.d(TAG, "cache write not scheduled: $t")
        }
    }

    private fun writeDirty() {
        pending.set(false)
        val snapshot: List<Pair<String, Map<String, String>>>
        synchronized(lock) {
            if (dirty.isEmpty()) return
            snapshot = dirty.map { it to held[it].orEmpty().toMap() }
            dirty.clear()
        }
        for ((namespace, entries) in snapshot) {
            try {
                dir.mkdirs()
                val json = JSONObject()
                for ((key, value) in entries) json.put(key, value)
                // Written beside the file and moved into place, so that a kill
                // halfway through leaves the old one whole.
                val tmp = File(dir, "$namespace.tmp")
                tmp.writeText(json.toString())
                if (!tmp.renameTo(fileFor(namespace))) {
                    fileFor(namespace).writeText(json.toString())
                    tmp.delete()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "could not write the $namespace cache: $t")
            }
        }
    }

    private fun fileFor(namespace: String) = File(dir, "$namespace.json")

    protected companion object {
        const val TAG = "CacheFile"

        /** Long enough for one card's lookups to become a single write. */
        const val WRITE_AFTER_MS = 3_000L
    }
}
