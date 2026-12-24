package com.musicd.sharecard.log

/**
 * Takes what must not be shared out of a line before it is kept.
 *
 * The diagnostics file is made to be sent to somebody. A webhook's address lets
 * whoever reads it post to that channel for ever, and the PIN and Roon's token
 * open this app and the household's Core.
 */
internal object Secrets {

    private const val HIDDEN = "[hidden]"

    private val webhook = Regex("""(/api/(?:v\d+/)?webhooks/\d+/)[\w-]+""")
    private val named = Regex(
        """((?:^|[?&\s"'{,])(?:pin|token|authorization|x-sharecard-pin)["']?\s*[=:]\s*["']?)[^&\s"',}]+""",
        RegexOption.IGNORE_CASE
    )

    fun hide(line: String): String =
        line.replace(webhook, "$1$HIDDEN").replace(named, "$1$HIDDEN")
}
