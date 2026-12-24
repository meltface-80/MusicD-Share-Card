package com.musicd.sharecard.settings

import com.musicd.sharecard.meta.Reviews

/**
 * What the household has switched on.
 *
 * Rooms and services are opt-in, so both sets hold what is on and start empty.
 * Kept on the server, because it changes what the server does: a service that is
 * off is not looked up and a room that is off is not asked.
 */
data class Settings(
    /** Streaming services switched on. */
    val enabledServices: Set<String> = emptySet(),
    /** Rooms switched on, by prefixed zone id. */
    val enabledZones: Set<String> = emptySet(),
    /**
     * Review sources switched on, or null while nobody has chosen. Some of these
     * are on by default, so "no choice yet" must differ from "chose nothing".
     */
    val enabledReviews: Set<String>? = null
) {

    fun serviceEnabled(id: String): Boolean = id in enabledServices

    fun zoneEnabled(id: String): Boolean = id in enabledZones

    /** Nothing may be shown yet. */
    val noZonesChosen: Boolean get() = enabledZones.isEmpty()

    fun withService(id: String, enabled: Boolean): Settings = copy(
        enabledServices = if (enabled) enabledServices + id else enabledServices - id
    )

    fun withZone(id: String, enabled: Boolean): Settings = copy(
        enabledZones = if (enabled) enabledZones + id else enabledZones - id
    )

    fun reviewEnabled(id: String): Boolean =
        enabledReviews?.contains(id) ?: Reviews.onByDefault(id)

    /** Starts from the defaults, so switching one off leaves the others alone. */
    fun withReview(id: String, enabled: Boolean): Settings {
        val current = enabledReviews ?: Reviews.ALL.filter { it.onByDefault }.mapTo(
            LinkedHashSet()
        ) { it.id }
        return copy(enabledReviews = if (enabled) current + id else current - id)
    }
}

/** Where [Settings] is kept. Only the gated settings route writes to it. */
interface SettingsStore {

    fun read(): Settings

    fun write(settings: Settings)

    companion object {
        /** Remembers nothing beyond this process. */
        fun inMemory(initial: Settings = Settings()): SettingsStore =
            object : SettingsStore {
                @Volatile
                private var held = initial
                override fun read(): Settings = held
                override fun write(settings: Settings) { held = settings }
            }
    }
}
