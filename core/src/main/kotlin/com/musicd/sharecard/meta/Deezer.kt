package com.musicd.sharecard.meta

/**
 * Deezer's API, which needs no key. It allows fifty requests in five seconds and does not say
 * whose they were, so everybody here takes turns at one [gate].
 */
internal object Deezer {
    const val HOST = "https://api.deezer.com"
    val gate = RateGate(100)
}
