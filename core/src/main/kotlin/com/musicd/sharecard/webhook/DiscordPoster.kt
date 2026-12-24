package com.musicd.sharecard.webhook

import com.musicd.sharecard.Log
import com.musicd.sharecard.log.HttpTrace
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Posts a card to a Discord webhook.
 *
 * The server posts and not the page, so the URL, which is a credential, is typed
 * once and never travels to the devices that open the page.
 */
class DiscordPoster(private val http: OkHttpClient = webhookHttpClient()) {

    /** What Discord said. [ok] is all the page needs; the rest is for the log. */
    data class Outcome(val ok: Boolean, val status: Int, val detail: String)

    /**
     * Sends [png] to [webhook] and nothing else: a caption would only repeat what
     * the card says.
     */
    fun post(webhook: Webhook, png: ByteArray): Outcome {
        if (png.isEmpty()) return Outcome(false, 0, "There is no card to post yet.")
        if (png.size > MAX_BYTES) {
            return Outcome(false, 0, "That card is larger than Discord will accept.")
        }

        val fields = ArrayList<String>(3)
        // Left out when unset, so the webhook's own settings in Discord apply.
        if (webhook.username.isNotEmpty()) {
            fields += "\"username\":" + quote(webhook.username)
        }
        if (webhook.avatarUrl.isNotEmpty()) {
            fields += "\"avatar_url\":" + quote(webhook.avatarUrl)
        }
        // Nothing here may notify a server, whatever text is added later.
        fields += "\"allowed_mentions\":{\"parse\":[]}"
        val payload = fields.joinToString(",", "{", "}")

        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("payload_json", payload)
            .addFormDataPart(
                "files[0]", "share-card.png", png.toRequestBody(PNG, 0, png.size)
            )
            .build()

        val request = Request.Builder()
            .url(webhook.url)
            .header("User-Agent", USER_AGENT)
            .post(body)
            .build()

        return try {
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                // Success is 204 with no body, or 200 with the message.
                if (response.isSuccessful) {
                    Log.i(TAG, "posted to ${webhook.name} (${response.code})")
                    Outcome(true, response.code, "Posted to ${webhook.name}.")
                } else {
                    Log.w(TAG, "${webhook.name} -> ${response.code}: ${text.take(200)}")
                    Outcome(false, response.code, explain(response.code, text))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "posting to ${webhook.name} failed: ${e.message}")
            Outcome(false, 0, "Could not reach Discord: ${e.message}")
        }
    }

    /**
     * Gives the webhook a picture from a photo.
     *
     * Discord fetches an `avatar_url` from its own servers, where a picture on a
     * home network is invisible, so the webhook is edited with the bytes instead.
     * [dataUri] is the `data:image/...;base64,` string the page made from a photo
     * it scaled down.
     */
    fun setAvatar(webhook: Webhook, dataUri: String, name: String = ""): Outcome {
        if (!dataUri.startsWith("data:image/")) {
            return Outcome(false, 0, "That is not an image.")
        }
        if (dataUri.length > MAX_AVATAR_CHARS) {
            return Outcome(false, 0, "That picture is too large — choose a smaller one.")
        }

        val payload = buildString {
            append('{')
            append("\"avatar\":").append(quote(dataUri))
            if (name.isNotEmpty()) append(",\"name\":").append(quote(name))
            append('}')
        }

        val request = Request.Builder()
            .url(webhook.url)
            .header("User-Agent", USER_AGENT)
            .patch(payload.toRequestBody(JSON))
            .build()

        return try {
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    Log.i(TAG, "set the picture on ${webhook.name}")
                    Outcome(true, response.code, "Picture updated.")
                } else {
                    Log.w(TAG, "avatar on ${webhook.name} -> ${response.code}: ${text.take(200)}")
                    Outcome(false, response.code, explain(response.code, text))
                }
            }
        } catch (e: Exception) {
            Outcome(false, 0, "Could not reach Discord: ${e.message}")
        }
    }

    /** Discord's status, as something the reader can act on. */
    private fun explain(status: Int, body: String): String = when (status) {
        401, 403 -> "Discord refused that webhook. It may have been revoked."
        404 -> "That webhook no longer exists in Discord — remove it here and add it again."
        413 -> "Discord says the card is too large."
        429 -> "Discord is rate-limiting this webhook. Try again shortly."
        in 500..599 -> "Discord is having trouble ($status). Try again shortly."
        else -> "Discord refused it ($status)." + body.take(140).let { if (it.isEmpty()) "" else " $it" }
    }

    private fun quote(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private companion object {
        const val TAG = "Discord"
        val PNG = "image/png".toMediaType()
        val JSON = "application/json".toMediaType()
        const val USER_AGENT = "MusicDShareCard (https://github.com/meltface-80/MusicD-Share-Card)"

        /** Discord's own limit for an attachment on a free server. */
        const val MAX_BYTES = 8 * 1024 * 1024

        /** Generous for a scaled-down avatar; catches a photo that never was. */
        const val MAX_AVATAR_CHARS = 400_000
    }
}

/** Uploading a picture takes longer than asking a speaker a question. */
fun webhookHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .callTimeout(60, TimeUnit.SECONDS)
    .addInterceptor(HttpTrace("Discord"))
    .build()
