package com.musicd.sharecard.source

import com.musicd.sharecard.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Something whose devices are found on the network. */
interface Searched {

    /** Shown beside the room name. */
    val name: String

    /** Asks the devices known from before. It takes milliseconds, because it searches for none. */
    fun askKnown() {}

    /** Searches the network for devices, which takes seconds. [pressed] when Refresh asked for it. */
    fun search(pressed: Boolean) {}
}

/**
 * When the house is looked over for devices, and who waits for it.
 *
 * First each source asks the devices it knows from before, which is quick, and then it
 * searches the network for others, which takes seconds. A question waits for the first and
 * never for the second. Nothing starts by itself: a look begins when somebody asks and the
 * last one is old, or when they press Refresh. One that found nothing is not repeated sooner.
 */
class HouseSearch(
    private val sources: List<Searched>,
    private val clock: () -> Long = System::currentTimeMillis
) {

    /** One look at the house. */
    private class Look(sources: Int, val startedAt: Long) {
        val asked = CountDownLatch(sources)
        val searched = CountDownLatch(sources)
    }

    private var last: Look? = null

    private val threads: ExecutorService = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "sharecard-search").apply { isDaemon = true }
    }

    /** Whether the house is still being searched, so that there may be more rooms than are known now. */
    val isGoing: Boolean
        get() {
            ready()
            return synchronized(this) { last }?.let { it.searched.count > 0 } ?: false
        }

    /** Waits until the devices known from before have been asked, and not for long. */
    fun ready() {
        look(pressed = false).asked.await(ASKING_MS, TimeUnit.MILLISECONDS)
    }

    /** Begins another look, for Refresh, without waiting for it. One that is still going will do. */
    fun begin() {
        look(pressed = true)
    }

    /** Waits until the house has been searched, which takes seconds. */
    fun finish() {
        look(pressed = false).searched.await(SEARCHING_MS, TimeUnit.MILLISECONDS)
    }

    fun stop() {
        threads.shutdownNow()
    }

    @Synchronized
    private fun look(pressed: Boolean): Look {
        val now = clock()
        last?.let { if (it.searched.count > 0 || !pressed && now - it.startedAt < FRESH_MS) return it }
        return Look(sources.size, now).also { look ->
            last = look
            for (source in sources) {
                // Refused only when the app is stopping, and then nobody may be left waiting.
                runCatching { threads.execute { over(source, look, pressed) } }.onFailure {
                    look.asked.countDown()
                    look.searched.countDown()
                }
            }
        }
    }

    /** Each source on a thread of its own, so that a slow one holds up nobody else. */
    private fun over(source: Searched, look: Look, pressed: Boolean) {
        val from = clock()
        attempt(source, "ask its devices", look.asked) { source.askKnown() }
        val asked = clock()
        attempt(source, "search", look.searched) { source.search(pressed) }
        Log.d(TAG, "${source.name}: known devices asked in ${asked - from} ms, searched in ${clock() - asked} ms")
    }

    private fun attempt(source: Searched, what: String, done: CountDownLatch, body: () -> Unit) {
        try {
            body()
        } catch (t: Throwable) {
            Log.w(TAG, "${source.name} would not $what: $t")
        } finally {
            done.countDown()
        }
    }

    private companion object {
        const val TAG = "Search"

        /** A speaker in the house answers in a few milliseconds. This is for one that has gone. */
        const val ASKING_MS = 1_500L

        /** Longer than any search takes, for one that never ends. */
        const val SEARCHING_MS = 30_000L

        const val FRESH_MS = 60_000L
    }
}
