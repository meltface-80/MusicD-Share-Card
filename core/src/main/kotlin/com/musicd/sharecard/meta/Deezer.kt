package com.musicd.sharecard.meta

/**
 * Deezer's API, which needs no key. It allows fifty requests in five seconds and does not say
 * whose they were, so everybody here goes through one [gate], which leaves a few to spare.
 */
internal object Deezer {
    const val HOST = "https://api.deezer.com"
    val gate = RateGate(intervalMs = 112, burst = 45)
}
