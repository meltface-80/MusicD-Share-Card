package com.musicd.sharecard.library

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Runs [jobs] side by side, no more than [threads] of them, and answers in their order. One
 * that throws is one failure and does not stop the others.
 */
internal fun <T> atOnce(jobs: List<() -> T>, threads: Int = 4): List<Result<T>> {
    if (jobs.isEmpty()) return emptyList()
    val pool = Executors.newFixedThreadPool(minOf(threads, jobs.size))
    try {
        return jobs.map { pool.submit(Callable(it)) }.map { job ->
            try {
                Result.success(job.get())
            } catch (e: ExecutionException) {
                Result.failure(e.cause ?: e)
            }
        }
    } finally {
        pool.shutdown()
    }
}

/**
 * Runs [jobs] side by side and hands their answers to [take] as they come, on this thread and
 * in the order of the jobs: first all that are there after [gatherMs], and then each when it is
 * ready.
 */
internal fun <T> asTheyCome(jobs: List<() -> T>, gatherMs: Long, take: (List<IndexedValue<Result<T>>>) -> Unit) {
    if (jobs.isEmpty()) return
    val ready = LinkedBlockingQueue<IndexedValue<Result<T>>>()
    val pool = Executors.newFixedThreadPool(jobs.size)
    try {
        jobs.forEachIndexed { at, job -> pool.execute { ready.put(IndexedValue(at, runCatching(job))) } }
        val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(gatherMs)
        var left = jobs.size
        while (left > 0) {
            val come = ArrayList<IndexedValue<Result<T>>>()
            while (come.size < left) {
                come += ready.poll(until - System.nanoTime(), TimeUnit.NANOSECONDS)
                    ?: if (come.isEmpty()) ready.take() else break
            }
            left -= come.size
            take(come.sortedBy { it.index })
        }
    } finally {
        pool.shutdown()
    }
}
