package com.musicd.sharecard.meta

import com.musicd.sharecard.roon.RoonApp

/**
 * The services this phone can open a record in, which are the ones every screen offers.
 *
 * Spotify is always one, because a record can be added to it wherever it plays. The others are
 * there while their app is on the phone. [isInstalled] is asked each time, so an app installed
 * today is offered the next time somebody looks.
 */
class ServicesHere(private val isInstalled: (String) -> Boolean) {

    fun offers(service: String): Boolean = all().any { it.service == service }

    fun all(): List<StreamingLinks.Service> =
        StreamingLinks.services().filter { it.service == StreamingLinks.SPOTIFY || isInstalled(it.app) }

    fun linksFor(artist: String?, album: String): List<StreamingLinks.Link> {
        val here = all().map { it.service }
        return StreamingLinks.forAlbum(artist, album).filter { it.service in here }
    }

    /** For the diagnostics, where "it is not offered" and "Android says it is not there" look alike. */
    fun notes(): List<String> = ASKED.map { "$it is " + if (isInstalled(it)) "installed" else "not installed" }

    companion object {
        /**
         * Every app Android is asked about. They have to be in the manifest too: Android answers
         * "not installed" for one that is not named there.
         */
        val ASKED: List<String> =
            StreamingLinks.services().filter { it.service != StreamingLinks.SPOTIFY }.map { it.app } + RoonApp.PACKAGES
    }
}
