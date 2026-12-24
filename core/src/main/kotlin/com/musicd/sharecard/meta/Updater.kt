package com.musicd.sharecard.meta

import com.musicd.sharecard.Log
import com.musicd.sharecard.bool
import com.musicd.sharecard.strOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Updating from inside the app: notice a newer APK, fetch it, check it, and hand
 * it to Android, which asks before it installs. An app cannot replace itself.
 *
 * All of it rests on one signing key. Android refuses an APK signed with another
 * and says only "App not installed", so a build the manifest calls unsigned is
 * never downloaded, and the reason is given instead.
 */
class Updater(
    private val http: OkHttpClient,
    private val currentVersion: String,
    private val manifestUrl: String,
    private val downloadDir: File,
    /** Hands the finished APK to Android's installer. */
    private val install: (File) -> Unit,
    /** Where GitHub names the newest commit on the branch in [manifestUrl]. Null to go without. */
    private val newestCommitUrl: String? = null
) {

    /** The page matches on [wire], so the two change together. */
    enum class Phase(val wire: String) {
        IDLE("idle"),
        CHECKING("checking"),
        DOWNLOADING("downloading"),
        VERIFYING("verifying"),
        AWAITING_INSTALL("installing"),
        ERROR("error")
    }

    data class Release(
        val version: String,
        val url: String,
        val sha256: String?,
        val notes: String?,
        /** Whether it carries the release key, without which it cannot install over this one. */
        val signed: Boolean
    )

    private data class State(
        val phase: Phase = Phase.IDLE,
        val error: String? = null,
        val latest: Release? = null,
        /** How much of the download has arrived, in percent. */
        val progress: Int = 0
    )

    private val state = AtomicReference(State())
    private val busy = AtomicBoolean(false)

    private fun isNewer(release: Release?): Boolean =
        release != null && compareVersions(release.version, currentVersion) > 0

    /** Why an update that is there cannot be installed over this app, or null. */
    private fun blockedReason(release: Release?): String? =
        if (release == null || release.signed) null
        else "This build isn't signed with a release key, so Android can't install " +
            "it over the top — uninstall the app first, then install ${release.version}."

    fun status(): JSONObject {
        val s = state.get()
        val latest = s.latest
        return JSONObject()
            .put("supported", true)
            .put("current", currentVersion)
            .put("available", isNewer(latest))
            .put("latest", latest?.version ?: JSONObject.NULL)
            .put("notes", latest?.notes ?: JSONObject.NULL)
            .put("url", latest?.url ?: JSONObject.NULL)
            .put("installable", latest != null && latest.signed)
            .put("blocked", blockedReason(latest) ?: JSONObject.NULL)
            .put("progress", s.progress)
            .put(
                "phase", JSONObject()
                    .put("name", s.phase.wire)
                    .put("error", s.error ?: JSONObject.NULL)
            )
    }

    /** Reads the manifest again, and answers with what it says. */
    fun check(): JSONObject {
        // What is on its way must not be forgotten by somebody looking again.
        if (busy.get()) return status()
        return accept(runCatching { fetchManifest() }.getOrNull())
    }

    /** What [check] does with whatever the manifest turned out to be. */
    internal fun accept(release: Release?): JSONObject {
        Log.i(TAG, "running $currentVersion, published: ${release?.version ?: "could not be read"}")
        state.set(
            if (release == null) State(Phase.ERROR, "Couldn't read the update manifest")
            else State(latest = release)
        )
        return status()
    }

    /**
     * The manifest as it is now. GitHub may hand out a file by its branch as it was five minutes
     * ago, and somebody pressing "Check again" is there for what changed since. By its commit
     * it is never an old one.
     */
    private fun fetchManifest(): Release? {
        val commit = newestCommitUrl?.let { get(it, accept = "application/vnd.github.sha") }?.trim()
        val pinned = commit?.takeIf(COMMIT::matches)?.let { get(manifestUrl.replace("/$BRANCH/", "/$it/")) }
        val body = pinned ?: get(manifestUrl) ?: return null
        return runCatching { JSONObject(body) }.getOrNull()?.let(::parseManifest)
    }

    /**
     * Reads one manifest, and refuses one this app should not follow.
     *
     * Its address names a file that is handed to Android's installer, so it has to
     * be on the host the manifest itself came from. One that could point anywhere
     * could install anything.
     */
    internal fun parseManifest(json: JSONObject): Release? {
        val version = json.strOrNull("version") ?: return null
        val url = json.strOrNull("url") ?: return null
        if (!url.startsWith("https://")) return null
        if (!sameHost(url, manifestUrl)) {
            Log.w(TAG, "manifest names a download on another host: $url")
            return null
        }
        // A manifest that does not say it is signed is taken as not signed.
        return Release(version, url, json.strOrNull("sha256"), json.strOrNull("notes"), json.bool("signed"))
    }

    /**
     * Starts fetching the newest APK, and returns at once: the page asks [status]
     * how it is going. A second tap while one is running starts nothing.
     */
    fun apply(runner: (Runnable) -> Unit): JSONObject {
        if (state.get().latest == null) check()
        val release = state.get().latest
        val refusal = when {
            release == null -> "There is no update to install"
            !isNewer(release) -> "This is already the newest version"
            else -> blockedReason(release)
        }
        if (release == null || refusal != null) {
            fail(refusal.orEmpty(), release)
        } else if (busy.compareAndSet(false, true)) {
            state.set(State(Phase.DOWNLOADING, latest = release))
            runner(Runnable { download(release) })
        }
        return status()
    }

    private fun download(release: Release) {
        try {
            Log.i(TAG, "downloading ${release.version} from ${release.url}")
            val apk = fetch(release) ?: return
            state.set(State(Phase.VERIFYING, latest = release))
            if (release.sha256 != null && !sha256(apk).equals(release.sha256, ignoreCase = true)) {
                apk.delete()
                fail("The download didn't match its checksum", release)
                return
            }
            Log.i(TAG, "${apk.length()} bytes, as published; handing them to Android")
            state.set(State(Phase.AWAITING_INSTALL, latest = release))
            install(apk)
        } catch (e: Throwable) {
            // Throwable: an Error here would leave the page downloading for ever.
            Log.w(TAG, "update failed", e)
            fail(e.message ?: "The update failed", release)
        } finally {
            busy.set(false)
        }
    }

    /** The APK on disk, or null having said why not. One file, replaced each time. */
    private fun fetch(release: Release): File? {
        downloadDir.mkdirs()
        downloadDir.listFiles()?.forEach { it.delete() }
        val target = File(downloadDir, "update.apk")
        http.newCall(Request.Builder().url(release.url).build()).execute().use { response ->
            val body = response.body
            val problem = when {
                !response.isSuccessful -> "The download failed (HTTP ${response.code})"
                body == null -> "The download was empty"
                body.contentLength() > MAX_BYTES -> "That download is far too large to be this app"
                else -> null
            }
            if (problem != null || body == null) {
                fail(problem.orEmpty(), release)
                return null
            }
            save(body, target, release)
        }
        return target
    }

    private fun save(body: ResponseBody, target: File, release: Release) {
        val total = body.contentLength()
        var done = 0L
        target.outputStream().use { out ->
            body.byteStream().chunks { buffer, read ->
                out.write(buffer, 0, read)
                done += read
                if (total > 0) {
                    state.set(State(Phase.DOWNLOADING, latest = release, progress = (done * 100 / total).toInt()))
                }
            }
        }
    }

    private fun fail(message: String, release: Release?) {
        Log.w(TAG, message)
        state.set(State(Phase.ERROR, message, release))
    }

    fun diagnostics(): List<String> = diagnostics { it.canWrite() }

    /**
     * How updating stands. The folder is the line worth having: everything else in
     * the app works without being able to write, and only the download fails.
     *
     * [writable] is a parameter because these tests may run as root, who may write
     * anywhere. It asks and does not try: making this report changes nothing.
     */
    internal fun diagnostics(writable: (File) -> Boolean): List<String> {
        val s = state.get()
        val latest = s.latest
        val folder = generateSequence(downloadDir) { it.parentFile }.firstOrNull { it.exists() }
        return listOf(
            "running $currentVersion",
            when {
                latest == null -> "nothing checked for yet this run"
                isNewer(latest) -> "${latest.version} is offered"
                else -> "${latest.version} is the newest published, so there is nothing to install"
            },
            when (s.phase) {
                Phase.ERROR -> "LAST ATTEMPT FAILED: ${s.error ?: "no reason recorded"}"
                Phase.IDLE -> "idle"
                else -> "in progress: ${s.phase.wire}"
            },
            when {
                folder == null -> "${downloadDir.path} does not exist and neither does anything above it"
                writable(folder) -> "${downloadDir.path} looks writable (checked ${folder.path})"
                else -> "${folder.path} IS NOT WRITABLE by this app — an update cannot be downloaded"
            }
        )
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            input.chunks { buffer, read -> digest.update(buffer, 0, read) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun get(url: String, accept: String = "*/*"): String? = try {
        http.newCall(Request.Builder().url(url).header("Accept", accept).build()).execute().use { response ->
            if (!response.isSuccessful) Log.w(TAG, "$url -> HTTP ${response.code}")
            if (response.isSuccessful) response.body?.string() else null
        }
    } catch (e: Exception) {
        Log.w(TAG, "$url failed: ${e.message}")
        null
    }

    companion object {
        private const val TAG = "Updater"

        /** Anything bigger than this is not this app. */
        private const val MAX_BYTES = 200L * 1024 * 1024
        private const val CHUNK = 64 * 1024

        private const val BRANCH = "main"
        private val COMMIT = Regex("[0-9a-f]{40}")

        private inline fun java.io.InputStream.chunks(each: (ByteArray, Int) -> Unit) {
            val buffer = ByteArray(CHUNK)
            while (true) {
                val read = read(buffer)
                if (read < 0) return
                each(buffer, read)
            }
        }

        internal fun sameHost(a: String, b: String): Boolean {
            fun host(url: String) = runCatching { URI(url).host }.getOrNull()?.lowercase()
            return !host(a).isNullOrEmpty() && host(a) == host(b)
        }

        /** Number by number, so that 1.0.10 is newer than 1.0.9. */
        fun compareVersions(a: String, b: String): Int {
            fun parts(v: String) = v.trim().split(".").map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
            val (left, right) = parts(a) to parts(b)
            return (0 until maxOf(left.size, right.size))
                .map { (left.getOrNull(it) ?: 0).compareTo(right.getOrNull(it) ?: 0) }
                .firstOrNull { it != 0 } ?: 0
        }
    }
}
