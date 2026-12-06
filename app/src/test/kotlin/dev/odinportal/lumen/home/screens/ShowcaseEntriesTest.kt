package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.store.StoreItem
import dev.odinportal.lumen.core.store.StoreState
import org.junit.Assert.assertEquals
import org.junit.Test

class ShowcaseEntriesTest {
    private fun item(store: String, title: String, discount: Int = 0, free: Boolean = false, owned: Boolean = false, image: String? = "x") =
        StoreItem(store, store, title, title, image, discount = discount, free = free, owned = owned, link = "https://example.test/$title", price = "$9")

    @Test
    fun selenesPictureCountFollowsTheScreenWidth() {
        assertEquals(4, showcaseCount(1920f))
        assertEquals(3, showcaseCount(1536f))
        assertEquals(2, showcaseCount(800f))
        assertEquals(8, showcaseCount(5000f))
    }

    /** `StoreShowcase.Fill`: free games then the biggest sales, skipping the headline's games, owned ones and repeats. */
    @Test
    fun storePicksSkipTheHeadlinesGames() {
        val state = StoreState(
            mapOf(
                "epic:free" to listOf(item("epic", "Headline Free", free = true), item("epic", "Second Free", free = true)),
                "steam:sale" to listOf(item("steam", "Top Sale", discount = 90), item("steam", "Mid Sale", discount = 50), item("steam", "Owned", discount = 70, owned = true)),
                "epic:sale" to listOf(item("epic", "Mid  sale", discount = 40), item("epic", "No Picture", discount = 60, image = null), item("epic", "Small Sale", discount = 10)),
            ),
        )
        assertEquals(listOf("Second Free", "Mid Sale", "Small Sale"), storePicks(state, 3).map { it.title })
    }
}
