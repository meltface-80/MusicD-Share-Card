package com.musicd.sharecard.spotify

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Counts what has changed, for whoever waits to hear of it. */
internal class Changes {

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private var count = 1

    val now: Int get() = lock.withLock { count }

    fun tell() = lock.withLock {
        count++
        changed.signalAll()
    }

    /** Waits until it is something else than [have], but no longer than [waitMs]. */
    fun after(have: Int, waitMs: Long): Int = lock.withLock {
        var left = TimeUnit.MILLISECONDS.toNanos(waitMs)
        while (count == have && left > 0) left = changed.awaitNanos(left)
        count
    }
}
