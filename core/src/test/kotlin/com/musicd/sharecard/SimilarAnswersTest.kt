package com.musicd.sharecard

import com.musicd.sharecard.meta.SimilarAnswers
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

    // ------------------------------------------------------- an album on Deezer

    // Deezer's list of an artist's albums has the singles and EPs in it too.

    @Test
    fun `a Deezer single is never offered as an album`() {
        val (title, year) = SimilarAnswers.deezerAlbum(
            JSONObject(
                """{"data": [
                     {"title": "Passion", "release_date": "1992-03-01", "record_type": "single"},
                     {"title": "High", "release_date": "1992-05-01", "record_type": "ep"},
                     {"title": "The Greatest Hits", "release_date": "1995-01-01",
                      "record_type": "compilation"},
                     {"title": "A Real Album", "release_date": "1996-09-09",
                      "record_type": "album"}
                   ]}"""
            )
        )
        assertEquals("A Real Album", title)
        assertEquals(1996, year)
    }

    @Test
    fun `an act with no album keeps its name and loses the record`() {
        val (title, year) = SimilarAnswers.deezerAlbum(
            JSONObject(
                """{"data": [
                     {"title": "Passion", "release_date": "1992-03-01", "record_type": "single"},
                     {"title": "Untyped", "release_date": "1993-03-01"}
                   ]}"""
            )
        )
        assertNull(title)
        assertNull(year)
    }

    @Test
    fun `a release type nobody has seen before is not suggested`() {
        val (title, _) = SimilarAnswers.deezerAlbum(
            JSONObject(
                """{"data": [{"title": "Something New", "release_date": "2030-01-01",
                              "record_type": "mixtape"}]}"""
            )
        )
        assertNull(title)
    }
}
