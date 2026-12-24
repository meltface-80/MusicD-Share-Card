package com.musicd.sharecard

import com.musicd.sharecard.meta.CacheStore
import com.musicd.sharecard.meta.TtlCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cache, and what it does with a shelf to write to, a broken one, or none at all. */
class TtlCacheTest {

    /** A shelf in memory that counts what it is asked to do. */
    private class FakeStore : CacheStore {
        val shelves = HashMap<String, MutableMap<String, String>>()
        var writes = 0
        var reads = 0
        var failOnPut = false

        override fun load(namespace: String): Map<String, String> {
            reads++
            return shelves[namespace].orEmpty().toMap()
        }

        override fun put(namespace: String, key: String, value: String) {
            if (failOnPut) throw IllegalStateException("no space left on device")
            writes++
            shelves.getOrPut(namespace) { LinkedHashMap() }[key] = value
        }

        override fun remove(namespace: String, key: String) {
            shelves[namespace]?.remove(key)
        }
    }

    private fun strings(store: CacheStore, ttl: Long = 60_000, max: Int = 8) =
        TtlCache<String, String>(
            ttl, max, TtlCache.Persist(store, "test", { it }, { it })
        )

    @Test
    fun `a cache with no shelf touches nothing and behaves as it always did`() {
        val cache = TtlCache<String, String>(60_000, 4)
        assertEquals("one", cache.get("a") { "one" })
        assertEquals("one", cache.get("a") { "two" })
        assertEquals("one", cache.peek("a"))
        assertNull(cache.peek("b"))
        cache.clear()
        assertNull(cache.peek("a"))
    }

    @Test
    fun `what was looked up once is there after a restart`() {
        val store = FakeStore()
        strings(store).get("massive attack||mezzanine") { "9.3" }

        // A second cache over the same store is what there is after a restart.
        val second = strings(store)
        assertEquals("9.3", second.get("massive attack||mezzanine") {
            throw AssertionError("it went and looked again")
        })
    }

    @Test
    fun `an entry that has expired is not served from the shelf`() {
        val store = FakeStore()
        strings(store, ttl = 60_000).get("k") { "old" }
        Thread.sleep(5)
        val strict = strings(store, ttl = 1)
        assertEquals("fresh", strict.get("k") { "fresh" })
    }

    @Test
    fun `a shelf that cannot be written does not break the lookup`() {
        val store = FakeStore()
        store.failOnPut = true
        val cache = strings(store)
        assertEquals("still works", cache.get("k") { "still works" })
        assertEquals("still works", cache.peek("k"))
    }

    @Test
    fun `rubbish on the shelf is skipped, not thrown`() {
        val store = FakeStore()
        store.shelves["test"] = linkedMapOf(
            "good" to "${System.currentTimeMillis()}|yes",
            "no-timestamp" to "yes",
            "bad-timestamp" to "not-a-number|yes",
            "empty" to ""
        )
        val cache = strings(store)
        assertEquals("yes", cache.peek("good"))
        assertNull(cache.peek("no-timestamp"))
        assertNull(cache.peek("bad-timestamp"))
        assertNull(cache.peek("empty"))
    }

    @Test
    fun `a value the codec refuses is simply not written down`() {
        val store = FakeStore()
        val cache = TtlCache<String, String>(
            60_000, 8,
            TtlCache.Persist(store, "test", { v -> v.takeIf { it != "half" } }, { it })
        )
        cache.get("a") { "whole" }
        cache.get("b") { "half" }
        assertEquals(setOf("a"), store.shelves["test"]?.keys)
        // It is still in memory.
        assertEquals("half", cache.peek("b"))
    }

    @Test
    fun `evicted from memory means evicted from the shelf`() {
        val store = FakeStore()
        val cache = strings(store, max = 3)
        for (k in listOf("a", "b", "c", "d", "e")) cache.get(k) { k }
        assertEquals(3, cache.size())
        assertTrue("the shelf kept ${store.shelves["test"]?.keys}", (store.shelves["test"]?.size ?: 0) <= 3)
    }

    @Test
    fun `the shelf is read once, not on every lookup`() {
        val store = FakeStore()
        val cache = strings(store)
        cache.get("a") { "1" }
        cache.peek("b")
        cache.get("c") { "3" }
        assertEquals("loading is a file read; it happens once", 1, store.reads)
    }

    @Test
    fun `the shelf is not read while the cache is being built`() {
        // The caches are built while the service has a few seconds to start in.
        val store = FakeStore()
        strings(store)
        assertEquals(0, store.reads)
    }
}
