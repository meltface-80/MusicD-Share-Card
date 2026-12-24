package com.musicd.sharecard.spotify

import com.musicd.sharecard.genre.Genres
import com.musicd.sharecard.genre.Place
import com.musicd.sharecard.genre.Years
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.library.recordKey

/** What others than Spotify know of a record: what people call its music, and the day it first came out. */
internal class Known(tags: List<String>, val released: String?) {
    val places: List<Place> = Genres.places(tags)
}

/**
 * Something in a library, with what is found out about it looked up in [book]. What it is sorted,
 * searched and narrowed by is worked out once: a phone takes seconds over that for a large library.
 */
internal class Filed(val kept: Kept, private val book: (key: String) -> Known? = { null }) {

    /** What it is looked up by, and [key] is what that is found under. */
    val recordName: Pair<String, String> get() = kept.by to kept.name
    val key: String by lazy { recordKey(kept.by, kept.name) }

    /** As the record itself is called, without the edition. */
    val name: String by lazy { Normalize.albumName(kept.name) }
    val nameKey: String by lazy { Normalize.act(name) }
    val byKey: String by lazy { Normalize.act(kept.by) }

    /** The words it is shown with, as they are typed: "R.E.M." is "r e m" and "rem", and no "(2015 Remaster)". */
    val words: String by lazy {
        val all = "$name ${kept.by}"
        val joined = all.replace(JOINTS, "")
        Normalize.text(all) + if (joined == all) "" else " " + Normalize.text(joined)
    }

    /** Null until it was looked up. */
    val known: Known? get() = book(key)

    val places: List<Place> get() = known?.places.orEmpty()

    /** Whether its name says that it is not the record as it first came out. */
    val isEdition: Boolean get() = name != kept.name.trim()

    /** The day the record first came out. Spotify has the day of the edition, which is no answer for a reissue. */
    val released: String get() = known?.released ?: kept.released.takeUnless { isEdition }.orEmpty()

    /** Every choice of a focus that this belongs to: "jazz", "alt:Shoegaze" and "1980". */
    fun tokens(): Set<String> = places
        .flatMap { listOfNotNull(it.genre.key, it.style?.let { style -> it.genre.key + ":" + style }) }
        .plus(listOfNotNull(Years.decadeOf(released)?.toString())).toSet()

    private companion object {
        val JOINTS = Regex("[.'’/&-]")
    }
}
