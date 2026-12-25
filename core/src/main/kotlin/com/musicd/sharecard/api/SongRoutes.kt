package com.musicd.sharecard.api

import com.musicd.sharecard.http.Request
import com.musicd.sharecard.http.Response
import com.musicd.sharecard.library.Normalize
import com.musicd.sharecard.spotify.Song
import com.musicd.sharecard.spotify.Spotify
import com.musicd.sharecard.spotify.SpotifyAlbums
import com.musicd.sharecard.spotify.SpotifyLists
import com.musicd.sharecard.spotify.SpotifyRefused
import org.json.JSONObject

/** The songs of an album or a playlist, to choose the one to begin with. */
internal class SongRoutes(private val spotify: Spotify?, private val access: Access) {

    /**
     * By its address, or by its names where the record was found somewhere else. `at` is a song's
     * place as Spotify counts them, and `artist` is only there where it is not the album's own.
     */
    fun read(request: Request): Response = access.guard(request) {
        LibraryRoutes.connected(spotify) { spotify ->
            val album = request.param("album").orEmpty().trim()
            val artist = request.param("artist").orEmpty().trim()
            val known = LibraryRoutes.address(request.param("uri"))
            if (known == null && album.isEmpty()) return@connected Json.error(400, "No album named.")
            val uri = known ?: spotify.addressOf(album, artist)
            val songs = spotify.lists.songs(uri) ?: throw SpotifyRefused(UNTOLD)
            val told = if (uri.startsWith(SpotifyAlbums.ALBUM)) ofAlbum(songs, artist) else ofPlaylist(songs)
            Json.obj(JSONObject().put("uri", uri).put("songs", Json.array(told)))
        }
    }

    private fun ofAlbum(songs: List<Song>, artist: String): List<JSONObject> {
        val isOne = songs.all { it.disc <= 1 }
        return songs.mapIndexed { at, song ->
            val isOwn = Normalize.text(song.artist) == Normalize.text(artist)
            song(at, song).put("number", song.number).put("disc", if (isOne) 0 else song.disc)
                .put("artist", if (isOwn) "" else song.artist)
        }
    }

    /** One that is no longer there still counts, and there is nothing to say about it. */
    private fun ofPlaylist(songs: List<Song>): List<JSONObject> = songs.withIndex()
        .filter { (_, song) -> song != SpotifyLists.NOTHING }
        .map { (at, song) -> song(at, song).put("number", at + 1).put("disc", 0).put("artist", song.artist) }

    private fun song(at: Int, song: Song) = JSONObject().put("at", at).put("uri", song.uri)
        .put("title", song.title).put("lengthMs", song.lengthMs).put("can", song.canPlay)

    private companion object {
        const val UNTOLD = "Spotify does not tell which songs are in this playlist. It keeps those of its own " +
            "playlists to itself, and a very long one takes too long to read."
    }
}
