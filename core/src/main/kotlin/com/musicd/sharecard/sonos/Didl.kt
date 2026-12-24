package com.musicd.sharecard.sonos

import java.net.URI

/**
 * What a player says is on its transport, as read out of DIDL-Lite.
 *
 * Every service fills these fields in differently, so the choosing between
 * them happens here and in [Didl], once, rather than in each caller.
 */
data class NowPlaying(
    /** Track title — `dc:title`. */
    val track: String = "",
    /** `upnp:album`. Empty for radio and for most line-in sources. */
    val album: String = "",
    /** `upnp:artist` if present, else `dc:creator`. */
    val artist: String = "",
    /** `upnp:albumArtist`, when the source bothers to send one. */
    val albumArtist: String = "",
    /** `upnp:albumArtURI` as sent, often player-relative. See [Didl.absoluteArt]. */
    val artUri: String = "",
    /** The transport URI. Its scheme tells a stream from a track. */
    val uri: String = "",
    /** `r:streamContent`: what a radio station announces, usually "Artist - Title". */
    val streamContent: String = ""
) {
    val isEmpty: Boolean
        get() = track.isEmpty() && album.isEmpty() && artist.isEmpty()

    /**
     * The artist to print on the card. The album artist wins, because on a
     * compilation the track's performer is not who the record is by.
     */
    val displayArtist: String get() = albumArtist.ifEmpty { artist }

    /**
     * What the card calls the record. Radio and line-in carry no album, so the
     * track title stands in, unless it is only a session id.
     */
    val displayAlbum: String
        get() = album.ifEmpty { if (Didl.looksLikeStreamId(track)) "" else track }
}

/**
 * DIDL-Lite, the metadata format UPnP players send.
 *
 * It arrives XML-escaped inside a SOAP element, and has been unescaped exactly
 * once by the time it gets here.
 */
object Didl {

    /** Sonos's word for "nothing is loaded", sent between tracks and while regrouping. */
    const val NOT_IMPLEMENTED = "NOT_IMPLEMENTED"

    fun parse(xml: String): NowPlaying {
        val trimmed = xml.trim()
        if (trimmed.isEmpty() || trimmed == NOT_IMPLEMENTED) return NowPlaying()
        val root = Xml.parse(trimmed) ?: return NowPlaying()

        // A track has one <item>; a radio station's metadata may have none, so
        // the root itself is read instead.
        val item = Xml.descendants(root)
            .firstOrNull { Xml.localName(it) == "item" || Xml.localName(it) == "container" }
            ?: root

        var track = ""
        var album = ""
        var artist = ""
        var creator = ""
        var albumArtist = ""
        var art = ""
        var res = ""
        var stream = ""

        // The item's own children only: a nested <desc> or a second <item>
        // must not overwrite the track that is playing.
        for (field in Xml.children(item)) {
            val value = Xml.text(field)
            if (value.isEmpty()) continue
            when (Xml.localName(field)) {
                "title" -> if (track.isEmpty()) track = value
                "album" -> if (album.isEmpty()) album = value
                "artist" -> if (artist.isEmpty()) artist = value
                // Kept apart from upnp:artist, or document order would decide
                // which wins. dc:creator is the broader credit ("Frank Ocean,
                // John Mayer") and upnp:artist the primary act.
                "creator" -> if (creator.isEmpty()) creator = value
                "albumArtist" -> if (albumArtist.isEmpty()) albumArtist = value
                "albumArtURI" -> if (art.isEmpty()) art = value
                "res" -> if (res.isEmpty()) res = value
                "streamContent" -> if (stream.isEmpty()) stream = value
            }
        }

        return NowPlaying(
            track = track,
            album = album,
            artist = artist.ifEmpty { creator },
            albumArtist = albumArtist,
            artUri = art,
            uri = res,
            streamContent = stream
        )
    }

    /**
     * Fills the gaps in a track's metadata from the transport's, field by field:
     * a radio stream sends a title per song and puts its own name on the
     * transport, and the card wants both.
     */
    fun merge(track: NowPlaying, media: NowPlaying): NowPlaying {
        if (media.isEmpty && media.artUri.isEmpty()) return track
        return NowPlaying(
            track = track.track.ifEmpty { media.track },
            album = track.album.ifEmpty { media.album },
            artist = track.artist.ifEmpty { media.artist },
            albumArtist = track.albumArtist.ifEmpty { media.albumArtist },
            artUri = track.artUri.ifEmpty { media.artUri },
            uri = track.uri.ifEmpty { media.uri },
            streamContent = track.streamContent.ifEmpty { media.streamContent }
        )
    }

    /**
     * An art URI made absolute against the player that sent it. Most services
     * are proxied through a relative `/getaa?...`; a public CDN link is returned
     * untouched.
     */
    fun absoluteArt(artUri: String, playerBaseUrl: String): String {
        val raw = artUri.trim()
        if (raw.isEmpty()) return ""
        if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) return raw
        return try {
            URI(playerBaseUrl.trimEnd('/') + "/").resolve(raw).toString()
        } catch (expected: Exception) {
            // Usually an unescaped character. The card draws without a cover.
            ""
        }
    }

    /**
     * An opaque machine id rather than a name: Roon streaming to a speaker sends
     * "Roon" plus 32 hex characters as the title. Kept narrow (one unbroken token
     * ending in a long run of hex) because a false match discards a real album.
     */
    fun looksLikeStreamId(text: String): Boolean {
        val t = text.trim()
        if (t.length < 16 || t.any { it.isWhitespace() }) return false
        val hexTail = t.takeLastWhile { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        return hexTail.length >= 16
    }

    /**
     * Splits a station's "Artist - Title" at the first separator, or null when
     * there is none: a bare track name must not have half of it read as an artist.
     */
    fun splitStreamContent(raw: String): Pair<String, String>? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        // Only a spaced dash separates. An unspaced one is part of a name ("Jay-Z").
        val match = Regex("\\s+[-–—]\\s+").find(text) ?: return null
        val artist = text.substring(0, match.range.first).trim()
        val title = text.substring(match.range.last + 1).trim()
        if (artist.isEmpty() || title.isEmpty()) return null
        return artist to title
    }
}
