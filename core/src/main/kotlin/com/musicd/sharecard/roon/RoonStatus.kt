package com.musicd.sharecard.roon

/**
 * Where the connection to Roon stands.
 *
 * ABSENT means the network was asked and has no Core, which is ordinary: most people do
 * not run Roon. ERROR is for a Core that was found and would not talk.
 */
enum class RoonStage { IDLE, DISCOVERING, CONNECTING, AWAITING_APPROVAL, PAIRED, ABSENT, ERROR }

data class RoonStatus(
    val stage: RoonStage,
    val coreId: String? = null,
    val coreName: String? = null,
    val detail: String? = null
)
