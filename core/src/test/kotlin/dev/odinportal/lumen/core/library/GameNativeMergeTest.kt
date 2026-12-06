package dev.odinportal.lumen.core.library

import dev.odinportal.lumen.core.metadata.IngestPolicy
import dev.odinportal.lumen.core.db.GameEntity
import dev.odinportal.lumen.core.steam.OwnedSteamGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameNativeMergeTest {
    private val owned = listOf(
        OwnedSteamGame(1687950, "Persona 5 Royal", 100, 0),
        OwnedSteamGame(620, "Portal 2", 0, 0),
        OwnedSteamGame(1091500, "Cyberpunk 2077: Phantom Liberty", 0, 0),
    )

    private fun entry(title: String, source: String, appId: Int) = GameNativeSyncParser.Entry(title, source, appId)

    @Test
    fun ownedGamesWithoutSyncFileAreNotInstalled() {
        val games = GameNativeSource.merge(listOf(entry("Persona 5 Royal", "STEAM", 1687950)), emptyMap(), owned)

        val states = games.associate { it.id to it.installState }
        assertEquals(
            mapOf(
                "gamenative:STEAM:1687950" to InstallState.INSTALLED,
                "gamenative:STEAM:620" to InstallState.NOT_INSTALLED,
                "gamenative:STEAM:1091500" to InstallState.NOT_INSTALLED,
            ),
            states,
        )
    }

    @Test
    fun withoutSyncFolderOwnedGamesAreUnknown() {
        val games = GameNativeSource.merge(null, emptyMap(), owned)

        assertEquals(setOf(InstallState.UNKNOWN), games.map { it.installState }.toSet())
        assertEquals(3, games.size)
    }

    @Test
    fun installedSteamGameKeepsSteamsExactNameAndTheSyncCover() {
        val games = GameNativeSource.merge(
            listOf(entry("Cyberpunk 2077_ Phantom Liberty", "STEAM", 1091500)),
            mapOf("Cyberpunk 2077_ Phantom Liberty" to "content://cover"),
            owned,
        )

        val cyberpunk = games.single { it.id == "gamenative:STEAM:1091500" }
        assertEquals("Cyberpunk 2077: Phantom Liberty", cyberpunk.title)
        assertEquals("content://cover", cyberpunk.artwork.coverUri)
        assertEquals(InstallState.INSTALLED, cyberpunk.installState)
    }

    @Test
    fun ownedGamesLaunchThroughGameNativeAndKeepTheirSteamAppId() {
        val portal = GameNativeSource.merge(emptyList(), emptyMap(), owned).single { it.title == "Portal 2" }

        assertEquals(GameSource.GAMENATIVE, portal.source)
        assertEquals(mapOf("app_id" to "620", "game_source" to "STEAM"), portal.launchExtras)
        assertNull(portal.artwork.coverUri)
        val entity = GameEntity(
            id = portal.id, source = portal.source.name, title = portal.title, packageName = portal.packageName,
            componentClass = portal.componentClass, iconUri = null, coverUri = null, heroUri = null, logoUri = null,
            launchExtras = portal.launchExtras, updatedAt = 0,
        )
        assertEquals(620, IngestPolicy.steamAppIdOf(entity))
    }

    @Test
    fun otherStoresAndUnownedSyncFilesStayInstalled() {
        val games = GameNativeSource.merge(
            listOf(entry("Hades", "EPIC", 12), entry("Family Shared", "STEAM", 999)),
            emptyMap(),
            owned,
        )

        assertEquals(InstallState.INSTALLED, games.single { it.id == "gamenative:EPIC:12" }.installState)
        assertEquals("Family Shared", games.single { it.id == "gamenative:STEAM:999" }.title)
        assertEquals(5, games.size)
    }

    @Test
    fun signedOutMergeIsTheSyncFolderAlone() {
        val games = GameNativeSource.merge(listOf(entry("Hades", "EPIC", 12)), emptyMap(), null)

        assertEquals(listOf("gamenative:EPIC:12"), games.map { it.id })
    }
}
