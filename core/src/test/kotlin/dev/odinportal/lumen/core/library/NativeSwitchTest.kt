package dev.odinportal.lumen.core.library

import android.net.Uri
import dev.odinportal.lumen.core.romm.RomMApi
import dev.odinportal.lumen.core.romm.RomMRom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Switch games as native ports (user, 2026-12-07): Peanuts Native and Banana Native play the `switch` folder's games. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NativeSwitchTest {
    private val switch = Emulation.systemForFolder("switch")!!
    private val switch2 = Emulation.systemForFolder("switch2")!!
    private val banana = Emulation.BANANA_NATIVE

    @Test
    fun theSwitchFolderHoldsNativePortsPlayedByPeanuts() {
        assertTrue(Emulation.isGameFile(switch, "Pokémon Legends Z-A [0100F43008C44000].nutshell"))
        assertTrue(Emulation.isGameFile(switch, "Metroid Dread.nup"))
        assertEquals("Pokémon Legends Z-A", Emulation.titleOf("Pokémon Legends Z-A [0100F43008C44000].nutshell"))
        assertEquals("dev.nxnative.android.peanuts", Emulation.resolveEmulator(switch, { true }, fileName = "Game.nup")?.packageName)
        assertEquals("Banana plays Switch 2 games only", null, Emulation.resolveEmulator(switch, { it == banana }, fileName = "Game.nup"))
        assertEquals("Banana Native", Emulation.emulatorName("dev.bananative.android"))
        assertTrue("kept out of the Android tab", "dev.nxnative.android.peanuts" in Emulation.emulatorPackages)
    }

    /** Eden plays dumps (.nsp, .xci) first; a native port's .nup only Peanuts, which can't open an .xci. */
    @Test
    fun eachSwitchFileGoesToAnEmulatorThatOpensIt() {
        val all = { _: String -> true }
        assertEquals("dev.eden.eden_emulator", Emulation.resolveEmulator(switch, all, fileName = "Game.xci")?.packageName)
        assertEquals("dev.eden.eden_emulator", Emulation.resolveEmulator(switch, all, fileName = "Game.nsp")?.packageName)
        assertEquals("dev.nxnative.android.peanuts", Emulation.resolveEmulator(switch, all, fileName = "Game.nup")?.packageName)
        assertEquals("dev.nxnative.android.peanuts", Emulation.resolveEmulator(switch, all, gameChoice = "dev.eden.eden_emulator", fileName = "Game.nup")?.packageName)
        assertEquals(null, Emulation.resolveEmulator(switch, { it == "dev.nxnative.android.peanuts" }, fileName = "Game.xci"))
        assertEquals(null, Emulation.resolveEmulator(switch, { it == "dev.nxnative.android.peanuts" }, fileName = "Game.nsp"))
        // Peanuts as the Switch's emulator is for its compiled games: a dump still goes to Eden (user, 2026-12-14)
        assertEquals("dev.eden.eden_emulator", Emulation.resolveEmulator(switch, all, systemChoice = "dev.nxnative.android.peanuts", fileName = "Game.nsp")?.packageName)
        assertEquals("Eden", Emulation.emulatorName("dev.eden.eden_emulator"))
    }

    /** Reddit, 2.0.0: Eden Nightly installed, yet Play said no Switch emulator was installed. */
    @Test
    fun edenNightlyAndOtherEdenBuildsPlaySwitchDumps() {
        val builds = mapOf(
            "dev.eden.eden_emulator.nightly" to "Eden Nightly",
            "dev.legacy.eden_emulator" to "Eden Legacy",
            "dev.legacy.eden_emulator.nightly" to "Eden Legacy Nightly",
        )
        for ((pkg, name) in builds) {
            val eden = Emulation.resolveEmulator(switch, { it == pkg }, fileName = "Game.xci")
            assertEquals(pkg, eden?.packageName)
            assertEquals(name, Emulation.emulatorName(pkg))
            assertTrue("kept out of the Android tab", pkg in Emulation.emulatorPackages)
            val intent = Emulation.intent(eden!!, Uri.parse("content://x/document/primary%3AROMs%2Fswitch%2FGame.xci"), "primary:ROMs/switch/Game.xci", "Game")
            assertEquals("$pkg/org.yuzu.yuzu_emu.activities.EmulationActivity", intent.component!!.flattenToString())
            assertEquals("android.nfc.action.TECH_DISCOVERED", intent.action)
            assertTrue("closing the game comes back to Lumen, not to Eden's screen", intent.flags and android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK != 0)
        }
        assertEquals("dev.eden.eden_emulator.nightly", Emulation.resolveEmulator(switch, { it == "dev.eden.eden_emulator.nightly" }, fileName = "Game.nsz")?.packageName)
    }

    @Test
    fun kenjiNxGetsTheGameInItsBootPath() {
        val kenji = Emulation.resolveEmulator(switch, { it == "org.kenjinx.android" }, fileName = "Game.nsp")!!
        val uri = Uri.parse("content://x/document/primary%3AROMs%2Fswitch%2FGame.nsp")
        val intent = Emulation.intent(kenji, uri, "primary:ROMs/switch/Game.nsp", "Game")
        assertEquals("org.kenjinx.android/org.kenjinx.android.MainActivity", intent.component!!.flattenToString())
        assertEquals("org.kenjinx.android.LAUNCH_GAME", intent.action)
        assertEquals(uri.toString(), intent.getStringExtra("bootPath"))
        assertEquals("Kenji-NX", Emulation.emulatorName("org.kenjinx.android"))
    }

    @Test
    fun noEmulatorNamesOnlyTheAppsThatOpenTheFile() {
        assertEquals("No emulator for Nintendo Switch is installed. Install Eden, Eden Duo or Kenji-NX.", Emulation.missingEmulatorMessage(switch, "Game.xci"))
        assertEquals("No emulator for Nintendo Switch is installed. Install Peanuts Native.", Emulation.missingEmulatorMessage(switch, "Game.nup"))
    }

    @Test
    fun aPeanutsEntryAlsoCarriesItsTitleId() {
        assertEquals("01007EF00011E000", Emulation.nutshellTitleId("/storage/emulated/0/ROMs/switch/Zelda [01007ef00011e000].nutshell"))
        assertEquals(null, Emulation.nutshellTitleId("/storage/emulated/0/ROMs/switch/Zelda [01007EF00011E000].nup"))
    }

    @Test
    fun aGameStartsThroughTheAppsLaunchAliasWithItsPath() {
        val launch = Emulation.resolveEmulator(switch2, { it == banana })!!
        val intent = Emulation.intent(launch, Uri.parse("content://x/document/primary%3AROMs%2Fswitch2%2Fgame.nup"), "primary:ROMs/switch2/game.nup", "Game")

        assertEquals("dev.bananative.android/dev.bananative.android.Launch", intent.component!!.flattenToString())
        assertEquals("/storage/emulated/0/ROMs/switch2/game.nup", intent.getStringExtra("game"))
    }

    /** User, 2026-12-14: one game has the same title ID in every version, on the server, dumped or compiled. */
    @Test
    fun aSwitchGamesTitleIdIsInItsNameOrItsFolders() {
        assertEquals("0100152000022000", Emulation.switchTitleId("Mario Kart 8 Deluxe [0100152000022000] [v1507328] (1G+1U+1D).xci"))
        assertEquals("01009D901BC56000", Emulation.switchTitleId("75D7-DC5F:ROMs/switch/Donkey Kong [01009d901bc56000][v0].nsp"))
        assertEquals("0100152000022000", Emulation.switchTitleId("75D7-DC5F:Peanuts Native/0100152000022000/Mario Kart 8 Deluxe.nup"))
        assertEquals(null, Emulation.switchTitleId("primary:ROMs/switch/Mario Kart 8 Deluxe.nup"))
        assertEquals("another console's file", null, Emulation.switchGameKey(mapOf(Emulation.EXTRA_SYSTEM to "gba", Emulation.EXTRA_DOCUMENT_ID to "x:gba/A [0100152000022000].gba")))
    }

    /** Switch 2 is a console of its own, played by Banana Native (user, 2026-12-14). */
    @Test
    fun switch2GamesPlayInBanana() {
        for (folder in listOf("switch2", "switch-2", "Nintendo Switch 2", "NS2")) assertEquals(folder, switch2, Emulation.systemForFolder(folder))
        for (file in listOf("Game.nup", "Game.nsp")) assertEquals(file, banana, Emulation.resolveEmulator(switch2, { true }, fileName = file)?.packageName)
        assertEquals(null, Emulation.resolveEmulator(switch2, { true }, fileName = "Game.xci"))
        assertEquals("Banana Native opens .nup and .nsp files, not .xci.", Emulation.missingEmulatorMessage(switch2, "Game.xci"))
        assertEquals("No emulator for Nintendo Switch 2 is installed. Install Banana Native.", Emulation.missingEmulatorMessage(switch2, "Game.nup"))
        val platform = dev.odinportal.lumen.core.romm.RomMPlatform(1, "switch-2", "switch-2", "Nintendo Switch 2", "switch-2", 1)
        assertEquals(switch2, RomMApi.systemFor(platform))
    }

    @Test
    fun theTitleIdTellsSwitch2FilesFromSwitchOnes() {
        assertEquals(switch2, Emulation.systemForFile("Donkey Kong Bananza [040074A01BF12000][v0].nsp"))
        assertEquals(switch, Emulation.systemForFile("Super Mario Odyssey [0100000000010000].nsp"))
        assertEquals(switch, Emulation.systemForFile("Game.nup"))
        assertEquals("040074A01BF12000", Emulation.switchTitleId("card:x/040074A01BF12000/Donkey Kong Bananza.nup"))
    }

    /** Super Mario Bros. Wonder's Switch 2 Edition is dumped with the Switch game's title ID: still another game. */
    @Test
    fun aSwitch2EditionIsNotTheSwitchGame() {
        fun entry(system: EmuSystem, documentId: String, app: String) =
            EmulationSource.entry(system, documentId, documentId.substringAfterLast('/'), "content://x", EmulatorChoices()) { it == app }
        val edition = entry(switch2, "card:ROMs/switch2/Wonder [010015100B514000].nup", banana)
        val compiled = entry(switch, "card:Peanuts Native/010015100B514000/Wonder.nup", Emulation.PEANUTS_NATIVE)
        val server = RomMApi.entry("abcd", RomMRom(1, "Wonder", "Wonder [010015100B514000].xci", 1, 1, false, null), switch2, "http://romm.local")
        val games = listOf(edition, compiled, server)
        assertEquals(listOf(edition.id, compiled.id), EmulationSource.oncePerSwitchTitle(games, EmulationSource.compiledTitles(games)).map { it.id })
    }

    private fun file(documentId: String, vararg installed: String) =
        EmulationSource.entry(switch, documentId, documentId.substringAfterLast('/'), "content://x", EmulatorChoices()) { it in installed }

    private fun onServer(id: Int, fileName: String) =
        RomMApi.entry("abcd", RomMRom(id, "Game $id", fileName, 1, 1, false, null), switch, "http://romm.local")

    /** User, 2026-12-14: games compiled in Peanuts showed as missing, and Play downloaded their dump from RomM again. */
    @Test
    fun aCompiledGameStandsForItsDumpAndTheServersCopy() {
        val peanuts = Emulation.PEANUTS_NATIVE
        val compiled = file("card:Peanuts Native/0100152000022000/Mario Kart 8 Deluxe.nup", peanuts)
        val dump = file("card:ROMs/switch/Mario Kart 8 Deluxe [0100152000022000][v0].nsp", peanuts)
        val other = file("card:ROMs/switch/Other [0100000000010000].nsp", peanuts)
        val games = listOf(compiled, dump, other, onServer(1, "Mario Kart 8 Deluxe [0100152000022000] [v1507328].xci"), onServer(2, "Wonder [010015100B514000].xci"))

        val kept = EmulationSource.oncePerSwitchTitle(games, EmulationSource.compiledTitles(games))

        assertEquals(listOf(compiled.id, other.id, "romm:abcd:2"), kept.map { it.id })
        assertEquals(InstallState.INSTALLED, kept.first().installState)
        assertEquals(peanuts, kept.first().packageName)
    }

    @Test
    fun aCompiledGameHidesNothingWithoutItsAppAndLeavesEdensDump() {
        val compiled = "card:Peanuts Native/0100152000022000/Mario Kart 8 Deluxe.nup"
        val dump = "card:ROMs/switch/Mario Kart 8 Deluxe [0100152000022000].xci"
        fun kept(vararg apps: String) = listOf(file(compiled, *apps), file(dump, *apps), onServer(1, "Mario Kart 8 Deluxe [0100152000022000].xci"))
            .let { EmulationSource.oncePerSwitchTitle(it, EmulationSource.compiledTitles(it)).size }
        assertEquals("Peanuts was uninstalled", 3, kept())
        assertEquals("Eden plays the dump", 2, kept(Emulation.PEANUTS_NATIVE, "dev.eden.eden_emulator"))
        assertEquals(1, kept(Emulation.PEANUTS_NATIVE))
    }

    /** What Peanuts Native is known to play, by title ID, on Switch only (user, 2026-12-14). */
    @Test
    fun peanutsSupportsTheGamesOfItsList() {
        fun extras(system: String, file: String) = mapOf(Emulation.EXTRA_SYSTEM to system, Emulation.EXTRA_DOCUMENT_ID to "card:ROMs/$system/$file")
        assertTrue(Emulation.peanutsSupports(extras("switch", "Donkey Kong Country Returns HD [01009D901BC56000] [v65536].xci")))
        assertTrue(Emulation.peanutsSupports(extras("switch", "x [01009d901bc56000].nsp")))
        assertFalse(Emulation.peanutsSupports(extras("switch", "Mario Party Superstars [01006FE013472000].nsp")))
        assertFalse(Emulation.peanutsSupports(extras("switch", "No title.nsp")))
        assertFalse(Emulation.peanutsSupports(extras("switch2", "x [01009D901BC56000].nup")))
    }
}
