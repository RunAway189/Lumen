package dev.odinportal.lumen.core.library

import dev.odinportal.lumen.core.steam.OwnedSteamGame
import org.junit.Assert.assertEquals
import org.junit.Test

class DroidDeckMergeTest {
    private val owned = listOf(
        OwnedSteamGame(1687950, "Persona 5 Royal", 100, 0),
        OwnedSteamGame(620, "Portal 2", 0, 0),
    )

    @Test
    fun ownedGamesWithoutAnExportedFileAreNotInstalled() {
        val games = DroidDeckSource.merge(listOf(DroidDeckFrontendFiles.Entry("Persona 5 Royal", "STEAM", "1687950")), owned)

        assertEquals(
            mapOf(
                "droiddeck:STEAM:1687950" to InstallState.INSTALLED,
                "droiddeck:STEAM:620" to InstallState.NOT_INSTALLED,
            ),
            games.associate { it.id to it.installState },
        )
    }

    @Test
    fun withoutAFolderOwnedGamesAreUnknownAndStoreGamesStayAsExported() {
        assertEquals(setOf(InstallState.UNKNOWN), DroidDeckSource.merge(null, owned).map { it.installState }.toSet())

        val games = DroidDeckSource.merge(listOf(DroidDeckFrontendFiles.Entry("Alan Wake 2", "EPIC", "42")), null)
        assertEquals(listOf("droiddeck:EPIC:42"), games.map { it.id })
        assertEquals(InstallState.INSTALLED, games.single().installState)
    }
}
