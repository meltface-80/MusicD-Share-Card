package com.musicd.sharecard.source

/**
 * One room and what it is playing. A silent room is still listed, or it would look
 * as if it had gone off the network.
 */
data class Room(val zone: ZoneRef, val playing: Playing?)

/** Whether this is a room, other than the device itself, with [steered] coming out of it. */
internal fun Room.plays(steered: Playing): Boolean =
    zone.id != steered.zoneId && playing != null && playing.state.isPlaying && isSameRecord(playing, steered)

/**
 * A record steered from this device, in the one of [rooms] that it comes out of. It keeps the names
 * the app on the device gives it. Null when no room is playing it.
 */
internal fun Playing.heardIn(rooms: List<Room>): Playing? {
    val room = rooms.firstOrNull { it.plays(this) } ?: return null
    return copy(
        source = room.zone.source, zoneId = room.zone.id, zoneName = room.zone.name,
        artUrl = artUrl.ifEmpty { room.playing?.artUrl.orEmpty() }
    )
}
