package com.musicd.sharecard.source

import com.musicd.sharecard.Log
import com.musicd.sharecard.meta.CacheStore

/**
 * Where one source's devices were last found. It is kept across a restart, so that they can
 * be asked at once instead of after a search of the network.
 */
class KnownAddresses(private val store: CacheStore, private val source: String) {

    fun read(): List<String> =
        quietly { store.load(SHELF)[source]?.lines()?.filter(String::isNotBlank) }.orEmpty()

    /** None at all is not kept: a phone away from home has not learned that the speakers are gone. */
    fun keep(addresses: List<String>) {
        if (addresses.isEmpty() || addresses == read()) return
        quietly { store.put(SHELF, source, addresses.joinToString("\n")) }
    }

    /** Throwable, because no failure to remember may cost a room. */
    private fun <T> quietly(body: () -> T): T? = try {
        body()
    } catch (t: Throwable) {
        Log.w("Known", "addresses of $source were not remembered: $t")
        null
    }

    companion object {
        private const val SHELF = "devices"

        fun none(source: String) = KnownAddresses(CacheStore.NONE, source)
    }
}
