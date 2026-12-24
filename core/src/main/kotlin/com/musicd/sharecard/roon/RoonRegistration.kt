package com.musicd.sharecard.roon

import org.json.JSONArray
import org.json.JSONObject

/** What this extension says about itself when it registers with a Core. */
internal object RoonRegistration {

    /** With the [token] from an earlier approval, Roon does not ask for another. */
    fun body(extension: RoonClient.ExtensionInfo, token: String?): JSONObject {
        val body = JSONObject()
            .put("extension_id", extension.id)
            .put("display_name", extension.displayName)
            .put("display_version", extension.version)
            .put("publisher", extension.publisher)
            .put("email", extension.email)
            .put("website", extension.website)
            .put("required_services", JSONArray().put(RoonServices.TRANSPORT))
            // Browsing is what queueing needs. It is optional because a required service
            // is a condition of pairing, and reading what is playing must not depend on
            // it.
            .put(
                "optional_services",
                JSONArray().put(RoonServices.IMAGE).put(RoonServices.BROWSE)
            )
            // Only what is answered: Roon uses a service as soon as it is listed.
            .put(
                "provided_services",
                JSONArray().put(RoonServices.PING).put(RoonServices.STATUS)
            )
        if (token != null) body.put("token", token)
        return body
    }
}
