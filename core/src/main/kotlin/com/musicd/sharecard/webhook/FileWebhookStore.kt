package com.musicd.sharecard.webhook

import com.musicd.sharecard.Log
import com.musicd.sharecard.str
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom

/**
 * Discord webhooks, kept in one JSON file.
 *
 * The file holds credentials: it belongs in the app's private directory and is
 * written owner-only. No route returns a URL, only [Webhook.masked].
 */
open class FileWebhookStore(private val file: File) : WebhookStore {

    private val lock = Any()

    private fun read(): JSONObject = synchronized(lock) {
        try {
            if (file.isFile) JSONObject(file.readText()) else JSONObject()
        } catch (e: Exception) {
            Log.w(TAG, "could not read ${file.name}: ${e.message}")
            JSONObject()
        }
    }

    private fun write(json: JSONObject) = synchronized(lock) {
        try {
            file.parentFile?.mkdirs()
            file.writeText(json.toString())
            // Owner only, in case the file was ever created differently.
            runCatching {
                file.setReadable(false, false)
                file.setReadable(true, true)
            }
        } catch (e: Exception) {
            Log.w(TAG, "could not write ${file.name}: ${e.message}")
        }
    }

    override fun all(): List<Webhook> {
        val array = read().optJSONArray("webhooks") ?: return emptyList()
        val out = ArrayList<Webhook>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.str("id")
            val url = o.str("url")
            if (id.isEmpty() || url.isEmpty()) continue
            out += Webhook(
                id,
                o.str("name").ifEmpty { "Discord" },
                url,
                o.str("username"),
                o.str("avatarUrl")
            )
        }
        return out
    }

    override fun add(webhook: Webhook) {
        val json = read()
        // The same URL again is a rename, not a second button for one channel.
        val kept = all().filter { it.id != webhook.id } + webhook
        json.put("webhooks", rows(kept))
        write(json)
    }

    override fun remove(id: String): Boolean {
        val before = all()
        val kept = before.filter { it.id != id }
        if (kept.size == before.size) return false
        write(read().put("webhooks", rows(kept)))
        return true
    }

    private fun rows(webhooks: List<Webhook>) = JSONArray().also { array ->
        for (w in webhooks) {
            array.put(
                JSONObject()
                    .put("id", w.id).put("name", w.name).put("url", w.url)
                    .put("username", w.username).put("avatarUrl", w.avatarUrl)
            )
        }
    }

    /** Six random digits, minted once and kept. Never derived from anything. */
    override fun pin(): String {
        read().str("pin").takeIf { it.length == PIN_LENGTH }?.let { return it }
        val random = SecureRandom()
        val pin = buildString { repeat(PIN_LENGTH) { append(random.nextInt(10)) } }
        write(read().put("pin", pin))
        Log.i(TAG, "minted a setup PIN")
        return pin
    }

    protected companion object {
        const val TAG = "Webhooks"
        const val PIN_LENGTH = 6
    }
}
