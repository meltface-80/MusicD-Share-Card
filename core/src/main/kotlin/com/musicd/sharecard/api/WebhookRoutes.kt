package com.musicd.sharecard.api

import com.musicd.sharecard.Log
import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.str
import com.musicd.sharecard.webhook.DiscordPoster
import com.musicd.sharecard.webhook.Webhook
import com.musicd.sharecard.webhook.WebhookRejected
import com.musicd.sharecard.webhook.WebhookStore
import com.musicd.sharecard.webhook.WebhookUrls
import org.json.JSONObject

/** The Discord webhooks a card can be posted to. No answer here carries a URL. */
internal class WebhookRoutes(
    private val webhooks: WebhookStore,
    private val discord: DiscordPoster,
    private val access: Access
) {

    /** Open to read, with each URL masked: the page draws a button per webhook. */
    fun list(request: Request): Response = Json.obj(
        JSONObject()
            .put(
                "webhooks",
                Json.array(
                    webhooks.all().map {
                        JSONObject()
                            .put("id", it.id)
                            .put("name", it.name)
                            .put("masked", it.masked)
                            .put("kind", it.kind)
                            .put("username", it.username)
                            .put("avatarUrl", it.avatarUrl)
                    }
                )
            )
            // So the page can ask for the PIN before somebody types a URL.
            .put("mayConfigure", access.mayConfigure(request))
    )

    fun add(request: Request): Response {
        val body = Json.body(request)
        val name = body.str("name").trim().take(40)
        val raw = body.str("url").trim()
        return try {
            val url = WebhookUrls.validate(raw)
            val webhook = Webhook(
                id = WebhookUrls.idFor(url),
                name = name.ifEmpty { "Discord" },
                url = url,
                username = WebhookUrls.validateUsername(body.str("username")),
                avatarUrl = WebhookUrls.validateAvatar(body.str("avatarUrl"))
            )
            webhooks.add(webhook)
            Log.i(API_TAG, "added webhook ${webhook.name} (${webhook.masked})")
            Json.obj(
                JSONObject().put("ok", true).put("id", webhook.id)
                    .put("name", webhook.name).put("masked", webhook.masked)
            )
        } catch (e: WebhookRejected) {
            Json.error(400, e.message ?: "That webhook URL was refused.")
        }
    }

    /**
     * `/api/webhooks/<id>`: DELETE removes it, POST `/post` sends a card to it and
     * POST `/avatar` gives it a picture.
     *
     * Posting a card is the one thing here that needs no PIN. It is the everyday
     * tap, and all it can do is put a picture of the owner's own album in the
     * owner's own channel.
     */
    fun one(request: Request): Response {
        val rest = request.path.removePrefix(PREFIX).trim('/')
        val id = rest.substringBefore('/')
        val action = rest.substringAfter('/', "")
        val webhook = webhooks.all().firstOrNull { it.id == id }
            ?: return Json.error(404, "No such webhook.")

        return when {
            request.method == "DELETE" -> access.guard(request) {
                webhooks.remove(id)
                Log.i(API_TAG, "removed webhook ${webhook.name}")
                Json.obj(JSONObject().put("ok", true))
            }
            request.method == "POST" && action == "post" -> postCard(request, webhook)
            request.method == "POST" && action == "avatar" ->
                access.guard(request) { setAvatar(request, webhook) }
            else -> Json.error(405, "That method is not used here.")
        }
    }

    /** The card arrives as the raw PNG: base64 would make it a third larger. */
    private fun postCard(request: Request, webhook: Webhook): Response {
        val png = request.body
        if (png.isEmpty()) return Json.error(400, "No card was sent.")
        return answer(discord.post(webhook, png))
    }

    /** The body is a `data:image/...;base64,` string the page has scaled down. */
    private fun setAvatar(request: Request, webhook: Webhook): Response {
        val dataUri = request.bodyText.trim()
        if (dataUri.isEmpty()) return Json.error(400, "No picture was sent.")
        return answer(discord.setAvatar(webhook, dataUri, webhook.username))
    }

    /** 502 when Discord refused: this app is fine and the other end said no. */
    private fun answer(outcome: DiscordPoster.Outcome): Response =
        if (outcome.ok) Json.obj(JSONObject().put("ok", true).put("detail", outcome.detail))
        else Json.error(502, outcome.detail)

    companion object {
        /** What the address of one webhook starts with. */
        const val PREFIX = "/api/webhooks/"
    }
}
