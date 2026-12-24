package com.musicd.sharecard.library

/** The first of each list, then the second of each, so that no list has to wait for another. */
internal fun <T> interleave(lists: List<List<T>>): List<T> =
    (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { at -> lists.mapNotNull { it.getOrNull(at) } }
