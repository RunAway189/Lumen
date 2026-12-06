package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.ui.GameView
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchTest {
    private fun view(title: String, state: InstallState = InstallState.INSTALLED) =
        GameView(fakeGame(0).copy(id = title, title = title, installState = state), null)

    @Test
    fun namesStartingWithTheQueryComeFirstThenInstalledThenByName() {
        val games = listOf(
            view("Hades II", InstallState.NOT_INSTALLED),
            view("Shades of Doom"),
            view("Hades"),
            view("The Ha-des Remix"),
            view("Portal"),
        )

        assertEquals(listOf("Hades", "Hades II", "Shades of Doom", "The Ha-des Remix"), findGames(games, "hades").map { it.title })
        assertEquals(emptyList<String>(), findGames(games, "   ").map { it.title })
    }

    @Test
    fun accentsAndPunctuationDontStopAMatch() {
        assertEquals("pokemonxy", searchKey("Pokémon: X & Y"))
        assertEquals(listOf("Pokémon: X & Y"), findGames(listOf(view("Pokémon: X & Y")), "pokemon x").map { it.title })
    }
}
