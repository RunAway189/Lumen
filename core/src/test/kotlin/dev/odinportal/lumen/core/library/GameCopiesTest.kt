package dev.odinportal.lumen.core.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GameCopiesTest {
    private fun game(id: String, title: String, source: GameSource, state: InstallState = InstallState.INSTALLED, offline: Boolean = false) =
        GameEntry(id = id, title = title, packageName = "p", component = null, source = source, lastPlayedAtMillis = null, totalPlayMillis = 0L, installState = state, hostOffline = offline)

    private val gameNative = game("gamenative:STEAM:1245620", "ELDEN RING", GameSource.GAMENATIVE, InstallState.NOT_INSTALLED)
    private val droidDeck = game("droiddeck:STEAM:1245620", "ELDEN RING", GameSource.DROIDDECK)
    private val moonlight = game("moonlight:pc:1", "Elden Ring", GameSource.MOONLIGHT)

    @Test
    fun aGameInThreeSourcesIsOneGameWithThreeCopies() {
        val library = listOf(gameNative, droidDeck, moonlight, game("android:x", "Other", GameSource.ANDROID_NATIVE))
        val groups = GameCopies.groups(library)
        assertEquals(2, groups.size)
        assertEquals(setOf(gameNative.id, droidDeck.id, moonlight.id), groups.first { it.size == 3 }.map { it.id }.toSet())
    }

    @Test
    fun theCopyOnTheDevicePlaysFirstThenAStreamThenTheRest() {
        val copies = GameCopies.copiesOf(gameNative, listOf(gameNative, droidDeck, moonlight))
        assertEquals(listOf(droidDeck.id, moonlight.id, gameNative.id), copies.map { it.id })
    }

    @Test
    fun aStreamOfAPcThatIsOffComesAfterGameNativesCopy() {
        val notInstalled = droidDeck.copy(installState = InstallState.NOT_INSTALLED)
        val off = moonlight.copy(hostOffline = true)
        val copies = GameCopies.copiesOf(gameNative, listOf(gameNative, notInstalled, off))
        assertEquals(GameSource.GAMENATIVE, copies.first().source)
    }

    @Test
    fun twoGamesOfOneSourceWithTheSameTitleStayTwo() {
        val a = moonlight
        val b = moonlight.copy(id = "moonlight:pc:2")
        assertEquals(2, GameCopies.groups(listOf(a, b)).size)
    }

    @Test
    fun androidAppsAndRomsAreNeverMergedByName() {
        val android = game("android:x", "Elden Ring", GameSource.ANDROID_NATIVE)
        val rom = game("rom:snes:x", "Elden Ring", GameSource.EMULATION)
        assertEquals(3, GameCopies.groups(listOf(moonlight, android, rom)).size)
        assertEquals(listOf(moonlight.id), GameCopies.copiesOf(moonlight, listOf(moonlight, android, rom)).map { it.id })
    }

    @Test
    fun steamCopiesAreOneGameWhateverTheirTitles() {
        val renamed = droidDeck.copy(title = "Elden Ring (GOTY)")
        assertEquals(1, GameCopies.groups(listOf(gameNative, renamed)).size)
    }

    @Test
    fun shortTitlesAreNotMatchedByName() {
        assertTrue(GameCopies.groups(listOf(game("a", "Up", GameSource.GAMENATIVE), game("b", "Up", GameSource.MOONLIGHT))).size == 2)
    }

    @Test
    fun historyIsSharedAcrossAllCopies() {
        val library = listOf(
            droidDeck.copy(totalPlayMillis = 1_000, lastPlayedAtMillis = 5L),
            moonlight.copy(totalPlayMillis = 2_000, lastPlayedAtMillis = 9L),
        )
        val shared = withSharedSteamHistory(library)
        assertEquals(listOf(3_000L, 3_000L), shared.map { it.totalPlayMillis })
        assertEquals(listOf(9L, 9L), shared.map { it.lastPlayedAtMillis })
        // each copy still knows its own
        assertEquals(listOf(5L to 1_000L, 9L to 2_000L), shared.map { it.withOwnHistory() }.map { it.lastPlayedAtMillis to it.totalPlayMillis })
        assertEquals("shared again from its own figures", shared, withSharedSteamHistory(shared.map { it.withOwnHistory() }))
    }

    /** One Switch game as a dump (Eden) and compiled (Peanuts): one game, its copies by app (user, 2026-12-14). */
    @Test
    fun aSwitchDumpAndItsCompiledGameAreOneGame() {
        fun switch(id: String, app: String, document: String, state: InstallState = InstallState.INSTALLED) =
            game("rom:switch:$id", "Mario Kart 8 Deluxe", GameSource.EMULATION, state)
                .copy(packageName = app, launchExtras = mapOf(Emulation.EXTRA_SYSTEM to Emulation.SWITCH, Emulation.EXTRA_DOCUMENT_ID to document))
        val dump = switch("a", "dev.eden.eden_emulator", "75D7:ROMs/switch/Mario Kart 8 Deluxe [0100152000022000][v0].xci")
        val compiled = switch("b", Emulation.PEANUTS_NATIVE, "75D7:Peanuts Native/0100152000022000/Mario Kart 8 Deluxe.nup")
        val other = switch("c", "dev.eden.eden_emulator", "75D7:ROMs/switch/Super Mario Odyssey [0100000000010000].nsp")
        assertEquals("the compiled game first", listOf(compiled.id, dump.id), GameCopies.copiesOf(dump, listOf(dump, compiled, other)).map { it.id })
        assertEquals(2, GameCopies.groups(listOf(dump, compiled, other)).size)
        assertEquals("one of them deleted", listOf(dump.id), GameCopies.copiesOf(dump, listOf(dump, other)).map { it.id })

        val both = listOf(Emulation.PEANUTS_NATIVE, "dev.eden.eden_emulator")
        assertEquals("both apps' icons on either", mapOf(dump.id to both, compiled.id to both), GameCopies.switchPlayers(listOf(dump, compiled, other)))

        val secondDump = dump.copy(id = "rom:switch:d")
        assertEquals("two files of one app stay two", 2, GameCopies.groups(listOf(dump, secondDump)).size)
        val onServer = compiled.copy(id = "romm:s:1", packageName = "", installState = InstallState.NOT_INSTALLED)
        assertEquals(2, GameCopies.groups(listOf(dump, onServer)).size)
        assertEquals(null, Emulation.switchPlayer(onServer))
        assertEquals(Emulation.PEANUTS_NATIVE, Emulation.switchPlayer(compiled))
    }

    /** Issue 18: ELDEN RING pinned from Winlator and GameHub is the same game as GameNative's, one copy per runner. */
    @Test
    fun runnerShortcutsAreCopiesOfThePcGameOnePerRunner() {
        val winlator = PinnedShortcuts.entry("com.winlator.cmod", "elden", "Elden Ring", null).let {
            game(it.id, it.title, GameSource.ANDROID_NATIVE).copy(packageName = it.packageName, launchExtras = it.launchExtras)
        }
        val gameHub = winlator.copy(id = "shortcut:gamehub", packageName = "gamehub.lite")
        val otherApp = winlator.copy(id = "shortcut:other", packageName = "com.example.tools")
        val groups = GameCopies.groups(listOf(gameNative, winlator, gameHub, otherApp))
        assertEquals(setOf(gameNative.id, winlator.id, gameHub.id), groups.first().map { it.id }.toSet())
        assertEquals("another app's shortcut stays its own game", listOf(otherApp.id), groups.last().map { it.id })
        assertEquals("com.winlator.cmod", PcRunners.runnerOf(winlator))
        assertEquals(null, PcRunners.runnerOf(gameNative))
    }
}
