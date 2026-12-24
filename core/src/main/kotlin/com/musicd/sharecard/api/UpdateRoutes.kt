package com.musicd.sharecard.api

import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.meta.Updater
import org.json.JSONObject
import java.util.concurrent.Executors

/** Finding out about a newer version, and installing it. */
internal class UpdateRoutes(
    private val updater: Updater?,
    private val version: String,
    private val access: Access
) {

    /**
     * The download runs here, so it holds no request thread while the page polls
     * [status]. One thread, so a second tap cannot start a second download.
     */
    private val downloads = Executors.newSingleThreadExecutor { r ->
        Thread(r, "sharecard-update").apply { isDaemon = true }
    }

    /**
     * `onDevice` is what the page hides the update bar on: the APK installs on the
     * device running this app, not on whatever is looking at the page.
     */
    fun status(request: Request): Response = withUpdater {
        it.status().put("onDevice", access.isLoopback(request.remoteAddress))
    }

    fun check(request: Request): Response = withUpdater { it.check() }

    fun install(request: Request): Response = withUpdater { updater ->
        updater.apply { runnable -> downloads.execute(runnable) }
    }

    /**
     * Skips [route], its gate included, on a host that cannot install anything.
     * There is nothing to protect, and the page reads the answer as "no update".
     */
    fun ifSupported(route: Route): Route =
        if (updater == null) { _ -> unsupported() } else route

    private fun withUpdater(answer: (Updater) -> JSONObject): Response =
        updater?.let { Json.obj(answer(it)) } ?: unsupported()

    private fun unsupported(): Response = Json.obj(
        JSONObject()
            .put("available", false)
            .put("current", version)
            .put("supported", false)
            .put("blocked", "Updates are only available in the Android app.")
    )
}
