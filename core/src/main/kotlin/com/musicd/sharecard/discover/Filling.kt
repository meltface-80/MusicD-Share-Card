package com.musicd.sharecard.discover

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * A screen while it is being filled, and whoever waits for it. What is on it stays where it is,
 * and the rest comes after.
 */
internal class Filling(private var screen: NewMusic.Screen = NewMusic.Screen(emptyList(), more = true)) {

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()

    val isOver: Boolean get() = lock.withLock { !screen.more }

    fun show(picks: List<NewMusic.Pick>) = change { it.copy(picks = it.picks + picks) }

    fun finish(whole: Boolean): NewMusic.Screen = change { it.copy(whole = whole, more = false) }

    /** The screen as soon as it holds more than [have] records or is finished, but no later than [waitMs]. */
    fun after(have: Int, waitMs: Long): NewMusic.Screen = lock.withLock {
        var left = TimeUnit.MILLISECONDS.toNanos(waitMs)
        while (screen.more && screen.picks.size <= have && left > 0) left = changed.awaitNanos(left)
        screen
    }

    private fun change(to: (NewMusic.Screen) -> NewMusic.Screen): NewMusic.Screen = lock.withLock {
        screen = to(screen)
        changed.signalAll()
        screen
    }
}
