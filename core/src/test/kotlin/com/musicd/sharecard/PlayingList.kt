package com.musicd.sharecard

import org.json.JSONObject

/**
 * Has [r7] play a list as Spotify does: what was put into its own queue comes first and is there
 * whatever is started, then the list, and then whatever it goes on with. It tells twenty songs.
 */
internal class PlayingList(private val r7: PlayingOnR7, private var list: List<String>, private var from: String?) {

    private val spotify = r7.spotify
    private val contexts = mutableMapOf(from to list)
    val byHand = mutableListOf<String>()
    var goesOnWith = listOf<String>()
    private var at = 0
    private var on = list.first()
    var atMs = 60_000L
        set(value) {
            field = value
            show()
        }

    /** Songs it leaves out: one that is gone, and those it may not play here. */
    var unplayable = setOf("")

    init {
        for (id in listOf("goo", "dirty", "mix", "own")) spotify.albums.getOrPut(id) { Triple(id, "Various", 200) }
        spotify.obeys = ::obey
        show()
    }

    fun goTo(song: Int) {
        at = song
        on = list[at]
        show()
    }

    fun set(what: String, value: Any) {
        spotify.player!!.put(what, value)
        show()
    }

    private val left: List<String> get() = list.drop(at + 1) + if (repeats) list.take(at + 1) else emptyList()
    private val repeats get() = spotify.player?.optString("repeat_state") == "context"

    /** Everything it will play from now on. */
    fun comes(): List<String> = byHand + left.filter { it !in unplayable }

    fun show() {
        val was = spotify.player
        spotify.plays(on.substringBefore('-'), on.substringAfter('-').toInt(), atMs, from)
        spotify.on(PlayingOnR7.R7)
        for (what in listOf("shuffle_state", "repeat_state", "is_playing")) {
            was?.opt(what)?.let { spotify.player!!.put(what, it) }
        }
        spotify.next = (comes() + goesOnWith).take(TOLD).map(::asTold)
    }

    private fun asTold(song: String) = spotify.coming(song.substringBefore('-'), song.substringAfter('-').toInt())

    private fun obey(command: String, said: JSONObject): Boolean {
        when (command.substringBefore('?')) {
            "next" -> next()
            "shuffle" -> spotify.player!!.put("shuffle_state", command.endsWith("true"))
            "play" -> {
                val songs = said.optJSONArray("uris")
                from = if (songs == null) said.getString("context_uri") else null
                list = if (songs == null) contexts.getValue(from)
                else List(songs.length()) { songs.getString(it).substringAfterLast(':') }
                at = said.optJSONObject("offset")?.getInt("position") ?: 0
                on = list[at]
                atMs = said.optLong("position_ms")
            }
            else -> return false
        }
        show()
        return true
    }

    fun next() {
        if (byHand.isEmpty()) on = list[++at] else on = byHand.removeAt(0)
        atMs = 0
    }

    private companion object {
        const val TOLD = 20
    }
}
