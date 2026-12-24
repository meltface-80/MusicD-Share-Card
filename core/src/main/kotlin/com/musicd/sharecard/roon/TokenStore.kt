package com.musicd.sharecard.roon

/**
 * What has to be remembered about Roon between runs: the token it gives when the user
 * enables the extension, without which every restart would ask for that again, and the
 * Core's address.
 *
 * Only the Roon client writes here. No route reads or writes any of it.
 */
interface TokenStore {

    /** The extension token Roon issued for a Core, or null before approval. */
    fun tokenFor(coreId: String): String?

    fun saveToken(coreId: String, token: String)

    /** The last Core's address, so that a restart need not look for it. */
    fun lastCore(): Pair<String, Int>?

    fun saveLastCore(host: String, port: Int)

    fun forgetLastCore()

    companion object {
        /** Remembers nothing, for the tests. */
        val NONE: TokenStore = object : TokenStore {
            override fun tokenFor(coreId: String): String? = null
            override fun saveToken(coreId: String, token: String) {}
            override fun lastCore(): Pair<String, Int>? = null
            override fun saveLastCore(host: String, port: Int) {}
            override fun forgetLastCore() {}
        }
    }
}
