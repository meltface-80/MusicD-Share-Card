package com.musicd.sharecard.roon

import com.musicd.sharecard.str
import org.json.JSONObject

/**
 * What a Roon zone is playing.
 *
 * In `three_line` the track is [line1], the artist [line2] and the album [line3]. The
 * shorter forms run them together, so they are used only when that one is missing.
 */
data class NowPlaying(
    val line1: String,
    val line2: String,
    val line3: String,
    val lengthSeconds: Int?,
    val seekPosition: Int?,
    val imageKey: String?
) {
    companion object {
        fun parse(o: JSONObject?): NowPlaying? {
            if (o == null) return null
            val three = o.optJSONObject("three_line")
            val two = o.optJSONObject("two_line")
            val one = o.optJSONObject("one_line")
            val src = three ?: two ?: one
            return NowPlaying(
                line1 = src?.str("line1").orEmpty(),
                line2 = src?.str("line2").orEmpty(),
                line3 = src?.str("line3").orEmpty(),
                lengthSeconds = o.optInt("length", -1).takeIf { it >= 0 },
                seekPosition = o.optInt("seek_position", -1).takeIf { it >= 0 },
                imageKey = o.str("image_key").takeIf { it.isNotEmpty() }
            )
        }
    }
}

data class Zone(
    val zoneId: String,
    val displayName: String,
    val state: String,
    val nowPlaying: NowPlaying?
) {
    val isPlaying: Boolean get() = state == "playing"

    companion object {
        fun parse(o: JSONObject): Zone {
            return Zone(
                zoneId = o.str("zone_id"),
                displayName = o.str("display_name"),
                state = o.str("state", "stopped"),
                nowPlaying = NowPlaying.parse(o.optJSONObject("now_playing"))
            )
        }
    }
}

/**
 * The zones, kept up to date from the subscribe_zones stream: one message with all of
 * them, and then one for every change. It is written by the socket's thread and read by
 * the request threads.
 */
class ZoneStore {
    /** Guards [zones] and [revision], and is what [awaitChange] waits on. */
    private val lock = Object()
    private val zones = LinkedHashMap<String, Zone>()
    private var revision = 0L

    /**
     * Goes up when a zone appears, goes, starts, stops or changes track. A new position
     * in the track does not count: Roon sends one about every second.
     */
    val version: Long get() = synchronized(lock) { revision }

    /** Blocks until [version] is past [since], or for [timeoutMs], and returns it. */
    fun awaitChange(since: Long, timeoutMs: Long): Long = synchronized(lock) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (revision <= since) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) break
            (lock as Object).wait(remaining)
        }
        revision
    }

    private fun bump() {
        revision++
        (lock as Object).notifyAll()
    }

    fun applySubscribed(body: JSONObject) = synchronized(lock) {
        zones.clear()
        body.optJSONArray("zones")?.let { arr ->
            for (i in 0 until arr.length()) {
                val z = Zone.parse(arr.getJSONObject(i))
                zones[z.zoneId] = z
            }
        }
        bump()
    }

    fun applyChanged(body: JSONObject) = synchronized(lock) {
        var material = false
        body.optJSONArray("zones_removed")?.let { arr ->
            for (i in 0 until arr.length()) zones.remove(arr.getString(i))
            if (arr.length() > 0) material = true
        }
        body.optJSONArray("zones_added")?.let { arr ->
            for (i in 0 until arr.length()) {
                val z = Zone.parse(arr.getJSONObject(i))
                zones[z.zoneId] = z
            }
            if (arr.length() > 0) material = true
        }
        body.optJSONArray("zones_changed")?.let { arr ->
            for (i in 0 until arr.length()) {
                val z = Zone.parse(arr.getJSONObject(i))
                zones[z.zoneId] = z
            }
            if (arr.length() > 0) material = true
        }
        body.optJSONArray("zones_seek_changed")?.let { arr ->
            for (i in 0 until arr.length()) {
                val e = arr.getJSONObject(i)
                val zoneId = e.str("zone_id")
                val existing = zones[zoneId] ?: continue
                val np = existing.nowPlaying ?: continue
                val pos = e.optInt("seek_position", -1).takeIf { it >= 0 } ?: continue
                zones[zoneId] = existing.copy(nowPlaying = np.copy(seekPosition = pos))
            }
        }
        if (material) bump()
    }

    fun clear() = synchronized(lock) {
        zones.clear()
        bump()
    }

    fun all(): List<Zone> = synchronized(lock) {
        zones.values.sortedBy { it.displayName.lowercase() }
    }

    fun byId(id: String?): Zone? =
        if (id == null) null else synchronized(lock) { zones[id] }
}
