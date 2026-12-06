package dev.odinportal.lumen.core.store

import dev.odinportal.lumen.core.metadata.MetadataHttp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneOffset

/** A description for every store's game when one exists somewhere keyless: Epic's feed, GOG's product page, Steam by name. */
@RunWith(RobolectricTestRunner::class)
class StoreDescriptionsTest {
    /** Answers each request from the first [routes] key the URL contains; fails on anything else. */
    private class RouteHttp(private val routes: Map<String, String>) : MetadataHttp {
        val asked = mutableListOf<String>()
        override suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray {
            asked += url
            val body = routes.entries.firstOrNull { url.contains(it.key) }?.value ?: error("unexpected request: $url")
            return body.toByteArray()
        }

        override suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): ByteArray = error("no posts")
    }

    private fun fixture(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()

    private val feeds = StoreFeeds(RouteHttp(emptyMap()), "PH", ZoneOffset.UTC)

    private fun gogItem(id: String, title: String) = StoreItem("gog", "GOG", id, title, null, link = "https://www.gog.com/en/game/x")

    @Test
    fun epicKeepsItsDescriptionUnlessItOnlyRepeatsTheName() {
        val lists = feeds.parseEpic(fixture("store_epic_ph.json"))
        assertTrue(lists.free.single().about!!.startsWith("Strange Antiquities is a game set in Undermere"))
        val json = """{"data":{"Catalog":{"searchStore":{"elements":[{"title":"Herds","description":"Herds","productSlug":"herds",
            "promotions":{"promotionalOffers":[{"promotionalOffers":[{"discountSetting":{"discountPercentage":0},"endDate":"2026-12-10T16:00:00.000Z"}]}]}}]}}}}"""
        assertNull(feeds.parseEpic(json).free.single().about)
    }

    @Test
    fun gogCatalogCarriesGenresAndDate() {
        val item = feeds.parseGog(fixture("store_gog_ph.json")).first()
        assertEquals("Role-playing · Turn-based · Survival", item.genres)
        assertEquals("28 Oct 2020", item.released)
    }

    @Test
    fun gogProductSkipsTheAddOnNoteForTheGamesOwnText() {
        val product = feeds.parseGogProduct(fixture("store_gog_product_alice_vr.json"))
        val about = product.about!!
        assertTrue(about, about.startsWith("Alice VR is a story-driven exploration game rich with puzzles"))
        assertFalse(about, about.contains("DLC"))
        assertTrue(about.length <= 420)
        assertEquals("27 Oct 2016", product.released)
        assertEquals(3, product.shots.size)
        assertTrue(product.shots.all { it.startsWith("https://images.gog-statics.com/") && it.endsWith("_1600.jpg") })
    }

    @Test
    fun gogProductReadsAPlainDescription() {
        val about = feeds.parseGogProduct(fixture("store_gog_product_witcher.json")).about!!
        assertTrue(about, about.startsWith("The Witcher is a role-playing game set in a dark fantasy world where moral ambiguity reigns."))
        assertFalse("no non-breaking spaces or line breaks left", about.contains(' ') || about.contains('\n'))
    }

    @Test
    fun gogPagesOfPicturesAndNotesHaveNoDescription() {
        assertNull("a version note and pictures", feeds.parseGogProduct(fixture("store_gog_product_witcher3.json")).about)
        assertNull("pictures, videos and a footnote", feeds.parseGogProduct(fixture("store_gog_product_cyberpunk.json")).about)
        assertNull(gogAbout(""))
    }

    @Test
    fun longTextIsCutAtASentence() {
        val sentence = "This sentence is about forty-five letters long. "
        val clipped = clipAbout(sentence.repeat(20))
        assertTrue(clipped.length <= 420)
        assertTrue(clipped.endsWith("long."))
        val words = clipAbout("word ".repeat(120).trim())
        assertTrue(words.endsWith("…") && words.length <= 421)
        assertEquals("short", clipAbout("short"))
    }

    @Test
    fun gogDetailsComeFromItsProductPage() = runBlocking {
        val http = RouteHttp(mapOf("api.gog.com/products/1170675521" to fixture("store_gog_product_alice_vr.json")))
        val details = StoreFeeds(http, "PH", ZoneOffset.UTC).details(gogItem("1170675521", "Alice VR").copy(genres = "Adventure · Puzzle", released = "27 Oct, 2016"))!!
        assertTrue(details.about!!.startsWith("Alice VR is a story-driven"))
        assertEquals("Adventure · Puzzle", details.genres)
        assertEquals("27 Oct, 2016", details.released)
        assertEquals(3, details.shots.size)
        assertEquals("one request: no Steam lookup when GOG has a description", 1, http.asked.size)
    }

    @Test
    fun withoutAGogDescriptionTheSameGameOnSteamGivesOne() = runBlocking {
        val http = RouteHttp(
            mapOf(
                "api.gog.com/products/1423049311" to fixture("store_gog_product_cyberpunk.json"),
                "cheapshark.com/api/1.0/games?exact=1" to """[{"gameID":"1","steamAppID":"1687950","external":"Persona 5 Royal"}]""",
                "appdetails" to fixture("steam/appdetails-1687950.json"),
            ),
        )
        val details = StoreFeeds(http, "PH", ZoneOffset.UTC).details(gogItem("1423049311", "Persona 5 Royal"))!!
        assertTrue(details.about!!.startsWith("Lead the Phantom Thieves of Hearts"))
        assertTrue("GOG's screenshots stay", details.shots.isNotEmpty())
    }

    @Test
    fun epicNeedsNoRequestForItsDescription() = runBlocking {
        val item = StoreItem("epic", "Epic Games", "terrascape", "TerraScape", null, link = "https://store.epicgames.com/p/terrascape", about = "Build gorgeous kingdoms.")
        assertEquals("Build gorgeous kingdoms.", feeds.details(item)!!.about)
    }

    @Test
    fun aGameFoundNowhereHasNoDetails() = runBlocking {
        val http = RouteHttp(mapOf("cheapshark.com/api/1.0/games?exact=1" to "[]"))
        val deal = StoreItem("deals", "IndieGala", "d1", "Nowhere", null, link = "https://www.cheapshark.com/redirect?dealID=d1")
        assertNull(StoreFeeds(http, "PH", ZoneOffset.UTC).details(deal))
    }

    @Test
    fun theOfflineCopyKeepsWhatTheListsCarried() {
        val item = StoreItem("gog", "GOG", "1", "Alice VR", null, link = "https://www.gog.com/en/game/alice_vr", about = "A", genres = "Adventure", released = "27 Oct, 2016")
        val back = StoreCache.read(StoreCache.write(StoreState(lists = mapOf("gog:sale" to listOf(item)), loadedAt = 1L, country = "PH")))
        assertEquals(item, back.list("gog:sale").single())
    }
}
