package com.musicd.sharecard.roon

/**
 * THE ROON APPS ON A PHONE, AND THE ONE THING THAT CAN BE DONE WITH THEM.
 *
 * Asked for: Discover should open a record in the app somebody actually uses,
 * with Roon named beside Spotify, Qobuz and TIDAL. Roon is the one that cannot
 * be handed a record. It publishes no URL scheme for an album and has no web
 * player; `roonarc://` exists and opens ARC on whatever screen it was last on.
 * Re-checked against RoonLabs' own forum, where it is still a feature request.
 *
 * So what is offered is said for what it is: the app opens, and the record's
 * name is on the clipboard to paste into Roon's own search. The page's button
 * reads "Open Roon", never "Find on Roon", because nothing here finds anything.
 *
 * WHAT LIVES HERE IS THE DECIDING, because `:app` has no tests: which package
 * is tried first, and what goes on the clipboard.
 */
object RoonApp {

    /** Roon itself, which drives a Core on the same network. */
    const val REMOTE = "com.roon.mobile"

    /** Roon ARC, which reaches that Core from anywhere and plays on the phone. */
    const val ARC = "com.roon.onthego"

    /**
     * Every package this app may ask Android about.
     *
     * ALSO NAMED IN THE MANIFEST. Since Android 11 an app cannot see another
     * one it has not declared, and the answer for an undeclared one is "not
     * installed" rather than an error. `RoonAppTest` keeps the two in step.
     */
    val PACKAGES: List<String> = listOf(REMOTE, ARC)

    /**
     * Which to open, best first.
     *
     * AT HOME AND AWAY ARE DIFFERENT APPS, which is Roon's design and not a
     * preference: the remote is useless without its Core on the network, and
     * ARC exists for when it is not. A Core this app is paired with right now
     * is the best evidence there is of which one somebody means, and whichever
     * is not installed is simply skipped by the caller.
     */
    fun order(coreHere: Boolean): List<String> =
        if (coreHere) listOf(REMOTE, ARC) else listOf(ARC, REMOTE)

    /**
     * What to paste into Roon's search box.
     *
     * The same folding the queue uses, for the same reason: a new release is
     * spelled the way a shop spells it, and "(Deluxe Edition)" is four words
     * for a search to fail on. See [RoonBrowse.searchInput].
     */
    fun searchText(artist: String, album: String): String =
        RoonBrowse.searchInput(album, artist)
}
