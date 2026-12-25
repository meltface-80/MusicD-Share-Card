package com.musicd.sharecard.device

import java.io.Closeable
import kotlin.math.roundToInt

/**
 * Tells when an app is turned up or down, by the keys of this phone or in the app itself. Android
 * says so by itself, so nothing has to ask again and again.
 */
fun interface VolumeWatch {

    /** [step] out of [steps], and whether that is another player, which the app is only steering. */
    data class Level(val step: Int, val steps: Int, val isElsewhere: Boolean) {

        /** Out of a hundred. [known] is finer than the steps are, and stays for as long as it fits. */
        fun percent(known: Int?): Int? = when {
            steps <= 0 -> null
            known != null && (known * steps / HUNDRED).roundToInt() == step -> known
            else -> (step * HUNDRED / steps).roundToInt()
        }
    }

    /**
     * Calls [changed] with how loud [app] is now, and with each change: [SILENT] while it is not
     * open. Null where Android does not let this app see what is playing.
     */
    fun start(app: String, changed: (Level) -> Unit): Closeable?

    companion object {
        val NONE = VolumeWatch { _, _ -> null }

        /** No player at all, so there is nothing to turn. */
        val SILENT = Level(0, 0, isElsewhere = false)

        private const val HUNDRED = 100.0
    }
}
