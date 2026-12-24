package com.musicd.sharecard.library

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask

/**
 * Does a piece of work once for everybody who wants it at the same time: the first to ask does
 * it, and the others wait for the answer. Nothing is kept afterwards, which is for a cache.
 */
internal class Once<K : Any, V> {

    private val going = ConcurrentHashMap<K, FutureTask<V>>()

    /** What [work] answers or throws, whoever of those asking for [key] did it. */
    fun get(key: K, work: () -> V): V {
        val mine = FutureTask(work)
        val task = going.putIfAbsent(key, mine) ?: mine
        if (task === mine) {
            mine.run()
            going.remove(key, mine)
        }
        try {
            return task.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }
}
