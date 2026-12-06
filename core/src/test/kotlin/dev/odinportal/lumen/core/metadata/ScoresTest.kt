package dev.odinportal.lumen.core.metadata

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The critics' and players' scores Selene shows on a game's page (Playnite's CriticScore and CommunityScore). */
@RunWith(RobolectricTestRunner::class)
class ScoresTest {
    private fun igdbGame(extra: String) = """{"data":{"id":119277,"name":"Genshin Impact"$extra}}"""

    @Test
    fun igdbRatingsBecomeWholeScores() {
        // IGDB-shaped ratings with fractions (83.29 and 78.59 for Genshin Impact, as seen on 2026-12-05)
        val game = Igdb.parseGame(igdbGame(""","aggregated_rating":83.28571428571429,"rating":78.58667157421047"""))!!
        assertEquals(83, game.criticScore)
        assertEquals(79, game.communityScore)
    }

    @Test
    fun missingOrOddIgdbRatingsAreLeftOut() {
        val none = Igdb.parseGame(igdbGame(""))!!
        assertNull(none.criticScore)
        assertNull(none.communityScore)
        val odd = Igdb.parseGame(igdbGame(""","aggregated_rating":null,"rating":0"""))!!
        assertNull(odd.criticScore)
        assertNull(odd.communityScore)
        assertNull(Igdb.score(JSONObject("""{"rating":140}"""), "rating"))
        assertEquals(100, Igdb.score(JSONObject("""{"rating":99.6}"""), "rating"))
    }

    @Test
    fun steamGivesMetacriticsScore() {
        val json = """{"1687950":{"success":true,"data":{"name":"Persona 5 Royal","metacritic":{"score":95,"url":"https://www.metacritic.com/"}}}}"""
        assertEquals(95, SteamStore.parseAppDetails(1687950, json)!!.metacritic)
        val without = """{"1687950":{"success":true,"data":{"name":"Persona 5 Royal"}}}"""
        assertNull(SteamStore.parseAppDetails(1687950, without)!!.metacritic)
    }

    @Test
    fun scoresSurviveTheDatabaseRow() {
        val metadata = GameMetadata(gameId = "g", criticScore = 88, communityScore = 71, fetchedAtMillis = 1)
        val back = MetadataMapping.toMetadata(MetadataMapping.toEntity(metadata, artBytes = 0))
        assertEquals(88, back.criticScore)
        assertEquals(71, back.communityScore)
        val blank = MetadataMapping.toMetadata(MetadataMapping.statusRow("g", "NOT_FOUND", 0, 1))
        assertNull(blank.criticScore)
        assertNull(blank.communityScore)
    }
}
