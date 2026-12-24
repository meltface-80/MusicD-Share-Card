package com.musicd.sharecard.device

/**
 * What the device itself is playing, as the Android shell reads it from the
 * system's media sessions. This holds the reading and the words for the report;
 * [DeviceSource] turns it into a room.
 *
 * Reading sessions needs notification access, and without it Android may simply
 * answer with an empty list. [Access] is carried beside the sessions so that "not
 * allowed to look" never reads as "nothing is playing".
 */
class DeviceAudio(private val read: () -> Report = { Report.UNSUPPORTED }) {

    /** Whether this build can see the device's own audio, and whether it may. */
    enum class Access {
        /** This device would not hand over its media sessions at all. */
        UNSUPPORTED,

        /** Android can, but this app has not been given notification access. */
        DENIED,

        GRANTED
    }

    /** One app holding a media session, as Android describes it. */
    data class Session(
        /** `com.spotify.music`. */
        val packageName: String,
        /** Android's own label for the app, where one could be found. */
        val label: String = "",
        /** PLAYING, PAUSED, STOPPED, NONE, or whatever the shell read. */
        val state: String = "",
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        /** `METADATA_KEY_ALBUM_ART_URI`, or empty. */
        val artUri: String = "",
        /** `"640x640"` where a bitmap was attached, else empty. */
        val artBitmap: String = "",
        /**
         * The sound comes out of something else: Spotify Connect to a speaker
         * still publishes a PLAYING session on the phone.
         */
        val remote: Boolean = false
    )

    /** [detail] is what the shell saw while deciding [access]. */
    data class Report(
        val access: Access,
        val sessions: List<Session> = emptyList(),
        val detail: String = ""
    ) {
        companion object {
            val UNSUPPORTED = Report(Access.UNSUPPORTED)
            val DENIED = Report(Access.DENIED)
        }
    }

    /**
     * What the shell can see right now. Never cached, because that is the
     * question. runCatching takes Throwable, which matters on the request path.
     */
    fun report(): Report = runCatching { read() }.getOrElse { Report.UNSUPPORTED }

    fun diagnostics(): List<String> = describe(report())

    // Public, because `:app` calls [listenerNote] and nothing on an internal
    // companion can be reached from another module.
    companion object {

        /** As many as anybody reads off a phone. */
        const val MAX_SESSIONS = 8

        /** The report, saying in every case what to do about it. */
        internal fun describe(report: Report): List<String> = when (report.access) {
            // Said rather than left out: a missing section reads as nothing wrong.
            Access.UNSUPPORTED -> listOf(
                "this device would not say which media sessions it has"
            )

            // Android 13 and later refuse this permission to an app installed
            // outside the Play Store until restricted settings are allowed, and
            // every update this app installs brings the block back.
            Access.DENIED -> listOf(
                "NOTIFICATION ACCESS IS NOT GRANTED — this is NOT the same as",
                "  nothing playing.",
                "  Settings -> Apps -> Special app access -> Notification access",
                "  IF THAT TOGGLE REFUSES (\"App was denied access\"), Android is",
                "  blocking it because this app was not installed from the Play",
                "  Store. Settings -> Apps -> this app -> the three dots at the",
                "  top -> Allow restricted settings, then grant it. It comes back",
                "  after every update, because the updater sideloads too.",
                "  NO THREE DOTS? They appear only once Android has refused, so",
                "  tap the toggle first, even if it looks greyed out."
            ) + detailLines(report)

            Access.GRANTED -> {
                val out = ArrayList<String>()
                val sessions = report.sessions
                if (sessions.isEmpty()) {
                    out += "notification access granted, and no app is holding a media session"
                    out += "  (so nothing on this phone is playing — the permission is fine)"
                    out += detailLines(report)
                } else {
                    out += "notification access granted, ${sessions.size} session(s)"
                    for (session in sessions.take(MAX_SESSIONS)) out += line(session)
                    if (sessions.size > MAX_SESSIONS) {
                        out += "  (${sessions.size - MAX_SESSIONS} more not listed)"
                    }
                }
                out
            }
        }

        /** The report in one entry of the log, which is written on every look. */
        internal fun summary(report: Report): String = when (report.access) {
            Access.GRANTED -> "${report.sessions.size} session(s)" +
                report.sessions.take(MAX_SESSIONS).joinToString("") { "\n" + line(it).trim() }
            else -> "access ${report.access}\n${report.detail}".trim()
        }

        private fun detailLines(report: Report): List<String> =
            report.detail.split("\n").filter { it.isNotBlank() }.map { "  $it" }

        /**
         * What was looked for, and what the system holds. [listed] says whether
         * this app is among the enabled listeners and [refused] whether the
         * system turned the call down.
         *
         * Other apps are counted and never named: this report gets pasted into
         * chats, and the list is somebody's installed software.
         */
        fun listenerNote(
            component: String,
            listed: Boolean,
            total: Int,
            refused: Boolean
        ): String {
            val where = if (listed) {
                "this app IS one of the $total the system lists"
            } else {
                "this app is NOT among the $total the system lists"
            }
            val what = when {
                refused && listed ->
                    "the system REFUSED the call even so — the grant is there and " +
                        "something else is wrong"
                refused -> "the system refused the call"
                listed -> "and no session came back, so nothing is playing"
                else -> "and no session came back"
            }
            return "looked for $component\n$where, $what"
        }

        /** One session on one line, with what it offers for a cover. */
        internal fun line(session: Session): String {
            val who = session.packageName +
                if (session.label.isNotBlank()) " (${session.label})" else ""
            val state = session.state.ifBlank { "no state" }
            val record = listOf(session.title, session.artist, session.album)
                .filter { it.isNotBlank() }
                .joinToString(" / ")
                .ifEmpty { "nothing described" }
            val where = if (session.remote) " (casting to another device)" else ""
            return "  $who - $state$where: $record - art: ${artNote(session)}"
        }

        /**
         * What kind of cover a session offers. The art proxy can fetch an https
         * uri as it is; a `content://` belongs to the other app and a bitmap has
         * no URL, so the report names which of them it was.
         */
        internal fun artNote(session: Session): String {
            val parts = ArrayList<String>()
            val uri = session.artUri.trim()
            if (uri.isNotEmpty()) {
                parts += when {
                    uri.startsWith("https://") -> "https uri, PROXYABLE AS IS ($uri)"
                    uri.startsWith("http://") -> "http uri ($uri)"
                    uri.startsWith("content://") -> "content uri, NOT FETCHABLE ($uri)"
                    else -> "uri ($uri)"
                }
            }
            if (session.artBitmap.isNotBlank()) {
                parts += "bitmap ${session.artBitmap}, no url"
            }
            return parts.joinToString(" + ").ifEmpty { "NONE" }
        }
    }
}
