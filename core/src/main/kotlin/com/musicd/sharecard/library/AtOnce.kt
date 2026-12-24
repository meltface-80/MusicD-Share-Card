package com.musicd.sharecard.library

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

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
