package com.musicd.sharecard.log

/**
 * Takes what must not be shared out of a line before it is kept.
 *
 * The diagnostics file is made to be sent to somebody. A webhook's address lets
 * whoever reads it post to that channel for ever, and the PIN and Roon's token
 * open this app and the household's Core. Spotify's tokens, and the code one is made
 * from, are the person's account.
 */
internal object Secrets {

    private const val HIDDEN = "[hidden]"

    private val webhook = Regex("""(/api/(?:v\d+/)?webhooks/\d+/)[\w-]+""")
    private val named = Regex(
        """((?:^|[?&\s"'{,])(?:pin|token|authorization|x-sharecard-pin)["']?\s*[=:]\s*["']?)[^&\s"',}]+""",
        RegexOption.IGNORE_CASE
    )

    private val spotify = Regex(
        """([?&](?:code|state|code_challenge)=|Bearer |""" +
            """\b(?:access_token|refresh_token|refreshToken|code_verifier|client_id|clientId)["']?\s*[=:]\s*["']?)""" +
            """[^&\s"',}]+"""
    )

    fun hide(line: String): String =
        line.replace(webhook, "$1$HIDDEN").replace(spotify, "$1$HIDDEN").replace(named, "$1$HIDDEN")
}
