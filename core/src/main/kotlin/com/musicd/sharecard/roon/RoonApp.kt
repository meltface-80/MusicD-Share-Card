package com.musicd.sharecard.roon

/**
 * Opening Roon's own app on the phone.
 *
 * Roon cannot be sent to a record: it has no link for one and no web player. So its app
 * is opened with the record's name on the clipboard, ready to paste into the search,
 * and the button says "Open Roon" and never "Find on Roon".
 */
object RoonApp {

    /** Roon itself, which drives a Core on the same network. */
    const val REMOTE = "com.roon.mobile"

    /** Roon ARC, which reaches that Core from anywhere and plays on the phone. */
    const val ARC = "com.roon.onthego"

    /**
     * Every package this app asks Android about. They have to be in the manifest too:
     * Android answers "not installed" for one that is not declared there.
     */
    val PACKAGES: List<String> = listOf(REMOTE, ARC)

    /**
     * Which to open, best first. The remote needs its Core on the network and ARC is for
     * when there is none, so a Core that is paired right now decides. The caller skips
     * one that is not installed.
     */
    fun order(coreHere: Boolean): List<String> =
        if (coreHere) listOf(REMOTE, ARC) else listOf(ARC, REMOTE)

    /** What to paste into Roon's search box. */
    fun searchText(artist: String, album: String): String =
        RoonSearch.input(album, artist)
}
