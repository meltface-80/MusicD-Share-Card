package com.musicd.sharecard

import com.musicd.sharecard.meta.CacheStore

/** A shelf that lives as long as the test, in place of the file. */
internal class MemoryStore : CacheStore {

    private val shelves = HashMap<String, MutableMap<String, String>>()

    override fun load(namespace: String) = shelves[namespace].orEmpty().toMap()

    override fun put(namespace: String, key: String, value: String) {
        shelves.getOrPut(namespace) { LinkedHashMap() }[key] = value
    }

    override fun remove(namespace: String, key: String) {
        shelves[namespace]?.remove(key)
    }
}
