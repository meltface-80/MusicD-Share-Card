package com.musicd.sharecard.library

/** One record's name, folded, so two spellings of it are one record. */
internal fun recordKey(artist: String, album: String): String =
    listOf(artist, album).joinToString("|") { name ->
        // "÷" and "×" are both albums, and neither has a letter to fold.
        Normalize.text(name).ifEmpty { name.trim().lowercase() }
    }
