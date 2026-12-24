package com.musicd.sharecard.roon

import org.json.JSONArray
import org.json.JSONObject

/**
 * The services this extension provides, where the Core asks and this app answers.
 *
 *   - status is the line under the extension's name on Roon's Extensions screen.
 *   - settings is the panel behind the gear, which Roon draws from a layout it is sent.
 *
 * Ping is the third and is answered in [MooSocket]. Nothing here knows about the
 * socket: a request comes in and an [Outcome] goes back. The shapes are those of
 * RoonLabs' own node-roon-api-status and node-roon-api-settings.
 */
class ExtensionServices {

    /** What the settings panel shows and what happens when it is saved. */
    interface Panel {
        /** Current values, keyed by the `setting` name of each widget. */
        fun values(): JSONObject

        /** The widgets Roon draws, in order. */
        fun layout(values: JSONObject): JSONArray

        /** Null when [values] will do, or the reason they will not, which Roon shows. */
        fun validate(values: JSONObject): String?

        /** Apply. Only ever called with values that [validate] accepted. */
        fun save(values: JSONObject)
    }

    /** One response to one Core request. */
    data class Reply(val verb: String, val name: String, val body: JSONObject? = null)

    /** A CONTINUE pushed to an existing subscription, on that request's id. */
    data class Push(val requestId: String, val name: String, val body: JSONObject)

    /** A [Reply] to the request, plus anything it caused to be pushed. */
    data class Outcome(val reply: Reply, val pushes: List<Push> = emptyList())

    private val statusSubscribers = LinkedHashSet<String>()
    private val settingsSubscribers = LinkedHashSet<String>()

    private var message: String = ""
    private var isError: Boolean = false

    /** Null where there is nothing to configure, and then settings are refused. */
    @Volatile
    var panel: Panel? = null

    /** Answers one request from the Core, or null for a service this does not provide. */
    @Synchronized
    fun onRequest(service: String, name: String, requestId: String, body: JSONObject?): Outcome? =
        when (service) {
            RoonServices.STATUS -> status(name, requestId)
            RoonServices.SETTINGS -> settings(name, requestId, body)
            else -> null
        }

    /**
     * Sets the status line and answers with the pushes that tell the subscribers. There
     * are none when nothing changed, because a reconnect reports the same stage often.
     */
    @Synchronized
    fun setStatus(message: String, isError: Boolean): List<Push> {
        if (message == this.message && isError == this.isError) return emptyList()
        this.message = message
        this.isError = isError
        return statusSubscribers.map { Push(it, "Changed", statusBody()) }
    }

    /** The socket is gone; the subscriptions on it went with it. */
    @Synchronized
    fun onDisconnected() {
        statusSubscribers.clear()
        settingsSubscribers.clear()
    }

    // ---------------------------------------------------------------- status

    private fun status(name: String, requestId: String): Outcome = when (name) {
        "subscribe_status" -> {
            statusSubscribers.add(requestId)
            Outcome(Reply(Moo.VERB_CONTINUE, "Subscribed", statusBody()))
        }
        "unsubscribe_status" -> {
            statusSubscribers.remove(requestId)
            Outcome(Reply(Moo.VERB_COMPLETE, "Unsubscribed"))
        }
        "get_status" -> Outcome(Reply(Moo.VERB_COMPLETE, "Success", statusBody()))
        else -> Outcome(Reply(Moo.VERB_COMPLETE, "InvalidRequest"))
    }

    private fun statusBody(): JSONObject =
        JSONObject().put("message", message).put("is_error", isError)

    // -------------------------------------------------------------- settings

    private fun settings(name: String, requestId: String, body: JSONObject?): Outcome {
        val panel = this.panel ?: return Outcome(Reply(Moo.VERB_COMPLETE, "InvalidRequest"))
        return when (name) {
            "subscribe_settings" -> {
                settingsSubscribers.add(requestId)
                Outcome(Reply(Moo.VERB_CONTINUE, "Subscribed", settingsBody(panel, panel.values())))
            }
            "unsubscribe_settings" -> {
                settingsSubscribers.remove(requestId)
                Outcome(Reply(Moo.VERB_COMPLETE, "Unsubscribed"))
            }
            "get_settings" ->
                Outcome(Reply(Moo.VERB_COMPLETE, "Success", settingsBody(panel, panel.values())))
            "save_settings" -> save(panel, requestId, body)
            else -> Outcome(Reply(Moo.VERB_COMPLETE, "InvalidRequest"))
        }
    }

    /**
     * A save arrives as a dry run while the user is typing and then for real. Each is
     * answered with the whole panel, because Roon redraws it from the answer. Only the
     * real one applies anything, and it is pushed to every subscriber but the one that
     * asked.
     */
    private fun save(panel: Panel, requestId: String, body: JSONObject?): Outcome {
        val submitted = body?.optJSONObject("settings")?.optJSONObject("values") ?: JSONObject()
        val dryRun = body?.optBoolean("is_dry_run", false) ?: false

        val error = panel.validate(submitted)
        if (error != null) {
            return Outcome(Reply(Moo.VERB_COMPLETE, "NotValid", settingsBody(panel, submitted, error)))
        }
        if (dryRun) {
            return Outcome(Reply(Moo.VERB_COMPLETE, "Success", settingsBody(panel, submitted)))
        }

        panel.save(submitted)
        val saved = panel.values()
        return Outcome(
            Reply(Moo.VERB_COMPLETE, "Success", settingsBody(panel, saved)),
            settingsSubscribers.filter { it != requestId }
                .map { Push(it, "Changed", settingsBody(panel, saved)) }
        )
    }

    /**
     * `{ settings: { values, layout, has_error } }`, the shape Roon draws. An [error] is
     * shown as one more widget, and `has_error` is what stops the save.
     */
    private fun settingsBody(panel: Panel, values: JSONObject, error: String? = null): JSONObject {
        val layout = panel.layout(values)
        if (error != null) {
            layout.put(JSONObject().put("type", "status").put("title", error))
        }
        return JSONObject().put(
            "settings",
            JSONObject()
                .put("values", values)
                .put("layout", layout)
                .put("has_error", error != null)
        )
    }
}
