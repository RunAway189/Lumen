package dev.odinportal.lumen.core.store

import dev.odinportal.lumen.core.metadata.MetadataHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class StoreFeedsTest {
    private object NoHttp : MetadataHttp {
        override suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray = error("offline")
        override suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): ByteArray = error("offline")
    }

    private val feeds = StoreFeeds(NoHttp, "PH", ZoneOffset.UTC)

    private fun fixture(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()

    @Test
    fun steamSearchReadsPricesInThePesoShape() {
        val items = feeds.parseSteamSearch(fixture("store_steam_search_ph.json"))
        assertTrue(items.size >= 5)
        val first = items.first()
        assertEquals("Cyberpunk 2077", first.title)
        assertEquals("1091500", first.steamAppId)
        assertEquals(70, first.discount)
        assertEquals("₱779.70", first.price)
        // written like the sale price beside it (QA 2026-12-05: "₱2,599" next to "₱779.70")
        assertEquals("₱2,599.00", first.oldPrice)
        assertEquals("https://store.steampowered.com/app/1091500", first.link)
        assertEquals("EA SPORTS FC™ 27", items[3].title)
    }

    @Test
    fun epicSplitsFreeNowFreeNextAndSales() {
        val lists = feeds.parseEpic(fixture("store_epic_ph.json"))
        val free = lists.free.single()
        assertEquals("Strange Antiquities", free.title)
        assertTrue(free.free)
        assertEquals("Free", free.price)
        assertEquals("₱449.99", free.oldPrice)
        assertEquals("Free until Dec 10", free.note)
        assertTrue(free.link.startsWith("https://store.epicgames.com/p/"))
        assertTrue("a mystery game has no page to open (Selene leaves it out)", lists.next.isEmpty())
        val sale = lists.sale.single { it.title == "TerraScape" }
        assertEquals("Epic gives the share you pay", 30, sale.discount)
        assertEquals("Sale ends Dec 21", sale.note)
    }

    @Test
    fun gogMarksDollarPricesWhenPesosArePicked() {
        val items = feeds.parseGog(fixture("store_gog_ph.json"))
        assertEquals(3, items.size)
        assertEquals("Dead Age 1 + 2 Bundle", items[0].title)
        assertEquals("US$1.49", items[0].price)
        assertEquals("US$29.59", items[0].oldPrice)
        assertEquals(95, items[0].discount)
        assertTrue(items[0].backdrop!!.endsWith("_1600.jpg"))
    }

    @Test
    fun xboxProductsHaveTheirArtAndGamePassNote() {
        val item = feeds.parseXboxProducts(fixture("store_xbox_ph.json")).single()
        assertEquals("33 Immortals", item.title)
        assertEquals("Game Pass", item.note)
        assertTrue(item.image!!.startsWith("https://store-images.s-microsoft.com/") && item.image!!.endsWith("?w=960"))
        assertEquals("https://www.xbox.com/games/store/p/9P8LR42PTRGJ", item.link)
    }

    @Test
    fun dealsNeedASharpPictureAndShowOneDealAGame() {
        val names = mapOf("30" to "IndieGala", "2" to "GamersGate")
        val none = feeds.parseDeals(fixture("store_deals.json"), names, emptyMap())
        assertTrue("no sharp pictures, no deals", none.isEmpty())
        val items = feeds.parseDeals(fixture("store_deals.json"), names, mapOf("315210" to "https://shared.akamai.steamstatic.com/a/capsule_616x353.jpg"))
        val deal = items.single()
        assertEquals("IndieGala", deal.storeName)
        assertTrue(deal.price!!.startsWith("US$"))
        assertTrue(deal.link.startsWith("https://www.cheapshark.com/redirect?dealID="))
    }

    @Test
    fun pricesTakeOneShape() {
        val sar = StorePrices("SAR")
        assertEquals("SR 57.25", sar.tidy("57,25 SR"))
        assertEquals("Rp 123,000", StorePrices("IDR").tidy("Rp 123 000"))
        assertEquals("C$9.99", StorePrices("CAD").tidy("CDN$ 9.99"))
        assertEquals("₱2,599", StorePrices("PHP").tidy("₱2,599.00"))
        assertEquals("₱779.70", StorePrices("PHP").tidy("₱779.70"))
        assertEquals("US$4.99", StorePrices("PHP").money(4.99, "USD"))
        assertEquals("$4.99", StorePrices("USD").money(4.99, "USD"))
        assertEquals("¥1,980", StorePrices("JPY").money(1980.0, "JPY"))
        assertEquals("Free to Play", StorePrices("USD").tidy("Free to Play"))
    }

    /** A price and the one it's down from are written alike: both with cents when either has them. */
    @Test
    fun aSalePriceAndItsOriginalAreWrittenAlike() {
        val php = StorePrices("PHP")
        assertEquals("₱779.70" to "₱2,599.00", php.alike("₱779.70", "₱2,599"))
        assertEquals("₱1,299" to "₱2,599", php.alike("₱1,299", "₱2,599"))
        assertEquals("US$0.49" to "US$9.99", php.alike("US$0.49", "US$9.99"))
        assertEquals("US$1,000.50" to "US$2,000.00", php.alike(php.money(1000.5, "USD"), php.money(2000.0, "USD")))
        assertEquals("Free" to "₱2,599", php.alike("Free", "₱2,599"))
        assertEquals("¥1,980" to "¥4,000", StorePrices("JPY").alike("¥1,980", "¥4,000"))
    }

    @Test
    fun steamCapsulesGetTheirDoubleSize() {
        val item = StoreItem("steam", "Steam", "1", "A", "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1/0123456789abcdef0123456789abcdef01234567/capsule_616x353.jpg", link = "https://x")
        assertEquals("https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1/0123456789abcdef0123456789abcdef01234567/capsule_616x353_2x.jpg", StoreFeeds.sharp(item))
        val header = item.copy(image = "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1/header.jpg", steamAppId = "1")
        assertEquals("https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1/capsule_616x353.jpg", StoreFeeds.sharp(header))
    }

    @Test
    fun ownedGamesMatchBySteamAppOrName() {
        val owned = StoreOwned(setOf("1091500"), setOf(storeKey("Hades II")))
        val base = StoreItem("gog", "GOG", "9", "HADES: II", null, link = "https://x")
        assertTrue(owned.has(base))
        assertTrue(owned.has(base.copy(title = "Cyberpunk", steamAppId = "1091500")))
        assertTrue(!owned.has(base.copy(title = "Hades")))
    }

    @Test
    fun theOfflineCopyReadsBackWhatWasWritten() {
        val item = StoreItem("steam", "Steam", "1", "Cyberpunk 2077", "https://a/b.jpg", price = "₱779.70", oldPrice = "₱2,599.00", discount = 70, link = "https://store.steampowered.com/app/1", steamAppId = "1")
        val state = StoreState(lists = mapOf("steam:sale" to listOf(item)), loadedAt = 123L, country = "PH")
        val back = StoreCache.read(StoreCache.write(state))
        assertEquals(state.lists, back.lists)
        assertEquals("PH", back.country)
        assertEquals(123L, back.loadedAt)
        assertNull(back.list("steam:sale").single().note)
    }
}
