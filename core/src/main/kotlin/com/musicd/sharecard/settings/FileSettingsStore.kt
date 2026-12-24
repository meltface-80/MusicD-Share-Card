package com.musicd.sharecard.settings

import com.musicd.sharecard.Log
import com.musicd.sharecard.str
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * [Settings] as one small JSON file.
 *
 * Held in memory after the first read, because every request asks. An unreadable
 * file means the defaults and never a server that will not start. Writes go to a
 * temporary file first, so a kill halfway leaves the old one whole.
 */
open class FileSettingsStore(private val file: File) : SettingsStore {

    private val lock = Any()

    @Volatile
    private var held: Settings? = null

    override fun read(): Settings {
        held?.let { return it }
        return synchronized(lock) {
            held ?: decode().also { held = it }
        }
    }

    override fun write(settings: Settings) {
        synchronized(lock) {
            held = settings
            try {
                file.parentFile?.mkdirs()
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(encode(settings))
                if (!tmp.renameTo(file)) {
                    file.writeText(encode(settings))
                    tmp.delete()
                }
            } catch (t: Throwable) {
                // The choice still holds until the process ends.
                Log.w(TAG, "could not write ${file.name}: $t")
            }
        }
    }

    private fun decode(): Settings = try {
        if (!file.isFile) Settings()
        else {
            val json = JSONObject(file.readText())
            Settings(
                enabledServices = strings(json.optJSONArray("enabledServices")),
                enabledZones = strings(json.optJSONArray("enabledZones")),
                // No key at all means nobody has chosen, which is not the same
                // as an empty choice.
                enabledReviews =
                    if (!json.has("enabledReviews") || json.isNull("enabledReviews")) null
                    else strings(json.optJSONArray("enabledReviews"))
            )
        }
    } catch (t: Throwable) {
        Log.w(TAG, "could not read ${file.name}, using defaults: $t")
        Settings()
    }

    /** `str`, because Android's own accessor answers "null" for a JSON null. */
    private fun strings(array: JSONArray?): Set<String> {
        if (array == null) return emptySet()
        val out = LinkedHashSet<String>()
        for (i in 0 until array.length()) {
            if (array.isNull(i)) continue
            val holder = JSONObject().put("v", array.get(i))
            holder.str("v").trim().takeIf { it.isNotEmpty() }?.let { out += it }
        }
        return out
    }

    private fun encode(settings: Settings) = JSONObject()
        .put("enabledServices", JSONArray(settings.enabledServices.toList()))
        .put("enabledZones", JSONArray(settings.enabledZones.toList()))
        .apply {
            // Written only once something is chosen, so that no key keeps
            // meaning the defaults.
            settings.enabledReviews?.let { put("enabledReviews", JSONArray(it.toList())) }
        }
        .toString()

    private companion object {
        const val TAG = "Settings"
    }
}
