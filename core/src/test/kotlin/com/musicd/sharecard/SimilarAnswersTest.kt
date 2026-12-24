package com.musicd.sharecard

import com.musicd.sharecard.meta.SimilarAnswers
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading the answers a suggestion is made from: the acts, and the album of each. */
class SimilarAnswersTest {

    // -------------------------------------------------------------- ListenBrainz

    @Test
    fun `ListenBrainz's answer is read however deeply it is nested`() {
        val nested = """[[{"artist_mbid": "x", "name": "Slint"}]]"""
        assertEquals(listOf("Slint"), SimilarAnswers.listenBrainzActs(nested).map { it.name })
        // A row without an id or a name is passed over.
        val ragged = """[{"name": "No Id"}, {"artist_mbid": "y"}, {"artist_mbid": "z", "name": "Bark Psychosis"}]"""
        assertEquals(listOf("Bark Psychosis"), SimilarAnswers.listenBrainzActs(ragged).map { it.name })
        assertTrue(SimilarAnswers.listenBrainzActs("not json at all").isEmpty())
    }

    // ------------------------------------------------------ an artist on Deezer

    @Test
    fun `a small act with its name to itself is still found`() {
        // The followers decide the order and nothing else.
        val candidates = SimilarAnswers.deezerCandidates(
            JSONObject("""{"data": [{"id": 5, "name": "The Sea Within"}]}"""),
            "The Sea Within"
        )
        assertEquals(1, candidates.size)
        assertEquals("5", candidates[0].id)
        assertEquals(0, candidates[0].fans)
    }

    @Test
    fun `rows carrying somebody else's name are dropped, not ranked`() {
        val candidates = SimilarAnswers.deezerCandidates(
            JSONObject(
                """{"data": [
                     {"id": 1, "name": "The Guess Who", "nb_fan": 9000000},
                     {"id": 2, "name": "The Who", "nb_fan": 5}
                   ]}"""
            ),
            "The Who"
        )
        assertEquals(listOf("2"), candidates.map { it.id })
    }

    @Test
    fun `OBSERVED an act is not taken for a more followed one whose name begins the same`() {
        val candidates = SimilarAnswers.deezerCandidates(
            JSONObject(
                """{"data": [
                     {"id": 3876, "name": "Air Supply", "nb_fan": 445221},
                     {"id": 64312862, "name": "Air", "nb_fan": 54},
                     {"id": 369, "name": "Air", "nb_fan": 345886}
                   ]}"""
            ),
            "Air"
        )
        assertEquals(listOf("369", "64312862", "3876"), candidates.map { it.id })
    }

    // ------------------------------------------------------- an album on Deezer

    // Deezer's list of an artist's albums has the singles and EPs in it too.

    private fun best(vararg rows: Triple<String, String?, Int>) = SimilarAnswers.bestKnownAlbum(
        JSONObject().put("data", JSONArray(rows.map { (title, type, fans) ->
            JSONObject().put("title", title).put("record_type", type ?: JSONObject.NULL).put("fans", fans)
        }))
    )

    @Test
    fun `the album most people keep is the one to start on, by its own name`() {
        assertEquals("Painkiller", best(
            Triple("Rocka Rolla", "album", 900), Triple("Painkiller (Expanded Edition)", "album", 49028),
            Triple("British Steel", "album", 31204)
        ))
    }

    @Test
    fun `a single, a concert or a collection is never offered as an album`() {
        assertEquals("Heaven or Las Vegas", best(
            Triple("Carolyn's Fingers", "single", 90_000), Triple("Tiny Dynamine", "ep", 90_000),
            Triple("Greatest Hits", "album", 90_000), Triple("The Very Best of Cocteau Twins", "album", 90_000),
            Triple("The End (Live)", "album", 90_000), Triple("BBC Sessions Box Set", "album", 90_000),
            Triple("Something New", "mixtape", 90_000), Triple("Untyped", null, 90_000),
            Triple("Heaven or Las Vegas", "album", 35_916)
        ))
        assertNull(best(Triple("Passion", "single", 5)))
        assertNull(SimilarAnswers.bestKnownAlbum(null))
    }
}
