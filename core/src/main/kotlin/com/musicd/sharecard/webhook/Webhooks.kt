package com.musicd.sharecard.webhook

import java.net.URI

/**
 * One place a card can be posted to.
 *
 * The URL is a credential and never leaves this process: anyone holding it can
 * post to the channel until it is deleted in Discord. Listings carry [masked].
 */
data class Webhook(
    val id: String,
    val name: String,
    val url: String,
    /**
     * The name Discord shows on the message; empty leaves it to the webhook's own
     * settings. The APP tag beside it is Discord's and cannot be removed.
     */
    val username: String = "",
    /** A public https image. Discord fetches it; this app never does. */
    val avatarUrl: String = ""
) {
    /**
     * Enough to recognise the webhook and not enough to use it: the id, which is
     * not a secret, and the first characters of the token, which is.
     */
    val masked: String
        get() {
            val parts = url.trimEnd('/').split('/')
            val token = parts.lastOrNull().orEmpty()
            val channelId = parts.getOrNull(parts.size - 2).orEmpty()
            val head = token.take(4)
            return if (channelId.isEmpty()) "…/${head}…" else "…/$channelId/$head…"
        }

    val kind: String get() = "Discord"
}

/** Where webhooks live between runs. */
interface WebhookStore {
    fun all(): List<Webhook>
    fun add(webhook: Webhook)
    fun remove(id: String): Boolean

    /**
     * What a device across the house must supply to change one. Shown only on the
     * device's own screen.
     */
    fun pin(): String

    companion object {
        /** Remembers nothing beyond this process. */
        fun inMemory(pin: String = "000000"): WebhookStore = object : WebhookStore {
            private val items = LinkedHashMap<String, Webhook>()
            override fun all(): List<Webhook> = items.values.toList()
            override fun add(webhook: Webhook) { items[webhook.id] = webhook }
            override fun remove(id: String): Boolean = items.remove(id) != null
            override fun pin(): String = pin
        }
    }
}

/** Why a value somebody typed in was refused, in words for them. */
class WebhookRejected(message: String) : Exception(message)

object WebhookUrls {

    /**
     * Discord's own hosts and nothing else. Any URL would let anyone on the LAN
     * aim this app at a host of their choosing.
     */
    private val HOSTS = setOf(
        "discord.com", "discordapp.com", "www.discord.com", "canary.discord.com",
        "ptb.discord.com"
    )

    /** The URL if it is a Discord webhook, or a refusal that says what is wrong. */
    fun validate(raw: String): String {
        val url = raw.trim()
        if (url.isEmpty()) throw WebhookRejected("Paste the webhook URL from Discord.")

        val uri = runCatching { URI(url) }.getOrNull()
            ?: throw WebhookRejected("That is not a URL.")

        if (!uri.scheme.equals("https", ignoreCase = true)) {
            throw WebhookRejected("A webhook URL must start with https://")
        }
        val host = uri.host?.lowercase()
            ?: throw WebhookRejected("That URL names no host.")
        if (host !in HOSTS) {
            throw WebhookRejected(
                "Only Discord webhooks are supported. That URL points at $host."
            )
        }
        if (!uri.path.startsWith("/api/webhooks/")) {
            throw WebhookRejected(
                "That is a Discord link but not a webhook. In Discord: Edit Channel → " +
                    "Integrations → Webhooks → Copy Webhook URL."
            )
        }
        val parts = uri.path.removePrefix("/api/webhooks/").split('/').filter { it.isNotEmpty() }
        if (parts.size < 2 || parts[1].length < 8) {
            throw WebhookRejected("That webhook URL looks truncated — copy the whole thing.")
        }
        return url
    }

    /** A display name Discord will accept: it refuses some words and long ones. */
    fun validateUsername(raw: String): String {
        val name = raw.trim()
        if (name.isEmpty()) return ""
        if (name.length > 80) throw WebhookRejected("That name is too long for Discord.")
        val folded = name.lowercase()
        if (folded.contains("clyde") || folded.contains("discord")) {
            throw WebhookRejected("Discord does not allow \u201Cclyde\u201D or \u201Cdiscord\u201D in a webhook name.")
        }
        return name
    }

    /**
     * An avatar URL Discord can fetch. Discord does the fetching, so an address on
     * the home network would silently fall back to the default picture.
     */
    fun validateAvatar(raw: String): String {
        val url = raw.trim()
        if (url.isEmpty()) return ""
        val uri = runCatching { URI(url) }.getOrNull()
            ?: throw WebhookRejected("That avatar is not a URL.")
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            throw WebhookRejected("An avatar URL must start with https://")
        }
        val host = uri.host?.lowercase().orEmpty()
        if (host.isEmpty()) throw WebhookRejected("That avatar URL names no host.")
        if (host == "localhost" || host.startsWith("192.168.") || host.startsWith("10.") ||
            host.startsWith("127.") || host.startsWith("172.")
        ) {
            throw WebhookRejected(
                "Discord fetches the avatar itself, so it has to be a public URL — " +
                    "an address on your own network is invisible to it."
            )
        }
        return url
    }

    /** A short, stable id, so the page can name a webhook without its URL. */
    fun idFor(url: String): String {
        val token = url.trimEnd('/').substringAfterLast('/')
        // A hash: an id ends up in paths and log lines, where the token must not.
        var hash = 0x811c9dc5.toInt()
        for (c in url) {
            hash = hash xor c.code
            hash *= 0x01000193
        }
        return (java.lang.Integer.toHexString(hash) + token.take(2)).take(10)
    }
}
