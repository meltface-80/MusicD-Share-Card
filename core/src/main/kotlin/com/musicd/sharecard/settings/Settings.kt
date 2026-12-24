package com.musicd.sharecard.settings

import com.musicd.sharecard.source.ZoneRef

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
    /** Whether the words about an album are looked up and drawn on its card. */
    val albumReviews: Boolean = true
) {

    fun serviceEnabled(id: String): Boolean = id in enabledServices

    fun zoneEnabled(id: String): Boolean = id in enabledZones

    /** Whether a room that [source] sees is switched on. */
    fun anyZoneOf(source: String): Boolean = enabledZones.any { it.startsWith(ZoneRef.idFor(source, "")) }

    /** Nothing may be shown yet. */
    val noZonesChosen: Boolean get() = enabledZones.isEmpty()

    fun withService(id: String, enabled: Boolean): Settings = copy(
        enabledServices = if (enabled) enabledServices + id else enabledServices - id
    )

    fun withZone(id: String, enabled: Boolean): Settings = copy(
        enabledZones = if (enabled) enabledZones + id else enabledZones - id
    )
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
