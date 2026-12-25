package com.musicd.sharecard.device

/** Counts how often the music on this phone has moved on, for a page that shows it. */
class PhoneMusic(watch: SongWatch) {

    private val last = HashMap<String, SongWatch.Heard>()
    private val hearing = Hearing<SongWatch.Heard>({ watch.start(null, it) }) { last.put(it.app, it) != it }

    /** Now, or once it is something else than [have], but after [waitMs] in any case. */
    internal fun after(have: Int?, waitMs: Long): Hearing.Count = hearing.after(have, waitMs)
}
