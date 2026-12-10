package dev.odinportal.lumen.core.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Which emulator a ROM plays in: its own choice, then its system's, then the first installed. */
class EmulatorChoiceTest {
    private val psx = Emulation.system("psx")!!
    private val duck = "com.github.stenzek.duckstation"
    private val retro = "com.retroarch.aarch64"
    private val retro32 = "com.retroarch.ra32"

    private fun installed(vararg packages: String): (String) -> Boolean = { it in packages }

    @Test
    fun theGamesChoiceComesBeforeTheSystemsAndTheSystemsBeforeTheFirstInstalled() {
        val all = installed(duck, retro, retro32)
        assertEquals(duck, Emulation.resolveEmulator(psx, all)?.packageName)
        assertEquals(retro, Emulation.resolveEmulator(psx, all, systemChoice = retro)?.packageName)
        assertEquals(retro32, Emulation.resolveEmulator(psx, all, gameChoice = retro32, systemChoice = retro)?.packageName)
    }

    @Test
    fun aChoiceThatIsNotInstalledOrNotForTheSystemFallsBack() {
        // the game's pick is gone: the system's
        assertEquals(retro, Emulation.resolveEmulator(psx, installed(duck, retro), gameChoice = retro32, systemChoice = retro)?.packageName)
        // both gone: the first installed
        assertEquals(duck, Emulation.resolveEmulator(psx, installed(duck), gameChoice = retro32, systemChoice = retro)?.packageName)
        // PPSSPP doesn't play PlayStation games
        assertEquals(duck, Emulation.resolveEmulator(psx, installed(duck, "org.ppsspp.ppsspp"), gameChoice = "org.ppsspp.ppsspp")?.packageName)
        assertNull(Emulation.resolveEmulator(psx, installed(), gameChoice = duck))
    }

    @Test
    fun discoveryGivesEachRomItsResolvedEmulator() {
        val docId = "primary:ROMs/psx/Crash Bandicoot (USA).chd"
        val uri = "content://com.android.externalstorage.documents/tree/primary%3AROMs/document/x"
        val id = GameIds.rom("psx", docId)
        val all = installed(duck, retro)

        val plain = EmulationSource.entry(psx, docId, "Crash Bandicoot (USA).chd", uri, EmulatorChoices(), all)
        assertEquals(id, plain.id)
        assertEquals("Crash Bandicoot", plain.title)
        assertEquals(duck, plain.packageName)
        assertEquals(duck, plain.launchExtras[Emulation.EXTRA_EMULATOR])
        assertEquals(InstallState.INSTALLED, plain.installState)

        val bySystem = EmulationSource.entry(psx, docId, "x.chd", uri, EmulatorChoices(systems = mapOf("psx" to retro)), all)
        assertEquals(retro, bySystem.packageName)
        assertEquals(retro, bySystem.launchExtras[Emulation.EXTRA_EMULATOR])

        val byGame = EmulationSource.entry(
            psx, docId, "x.chd", uri, EmulatorChoices(systems = mapOf("psx" to retro), games = mapOf(id to duck)), all,
        )
        assertEquals(duck, byGame.packageName)

        // another game's choice doesn't count
        val other = EmulationSource.entry(psx, docId, "x.chd", uri, EmulatorChoices(games = mapOf("rom:psx:other" to retro)), all)
        assertEquals(duck, other.packageName)

        val none = EmulationSource.entry(psx, docId, "x.chd", uri, EmulatorChoices(), installed())
        assertEquals("", none.packageName)
        assertFalse(Emulation.EXTRA_EMULATOR in none.launchExtras)
        assertEquals(InstallState.UNKNOWN, none.installState)
    }

    @Test
    fun aGamesPickMadeTheSystemsDefaultLeavesTheGameFollowingIt() {
        val id = GameIds.rom("psx", "primary:ROMs/psx/a.chd")
        val choices = EmulatorChoices(systems = mapOf("psx" to duck), games = mapOf(id to retro, "other" to duck))
            .withSystemFromGame(id, "psx", retro)
        assertEquals(mapOf("psx" to retro), choices.systems)
        assertEquals(mapOf("other" to duck), choices.games)
        assertEquals(retro, EmulationSource.entry(psx, "primary:ROMs/psx/a.chd", "a.chd", "content://x", choices, installed(duck, retro)).packageName)
    }

    @Test
    fun choicesSurviveTheirPreferenceForm() {
        val map = mapOf("rom:psx:primary:ROMs/psx/A = B.chd" to duck, "psx" to retro)
        assertEquals(map, EmulatorChoices.decode(EmulatorChoices.encode(map)))
        assertEquals(emptyMap<String, String>(), EmulatorChoices.decode(setOf("broken", "=x", "y=")))
        assertEquals(emptyMap<String, String>(), EmulatorChoices.decode(null))
    }

    @Test
    fun emulatorsHaveTheirNamesAndTwoOfOneNameSayTheirPackage() {
        assertEquals("DuckStation", Emulation.emulatorName(duck))
        assertEquals("RetroArch", Emulation.emulatorName(retro))
        assertEquals("RetroArch", Emulation.emulatorLabel(retro, listOf(duck, retro)))
        assertEquals("RetroArch ($retro32)", Emulation.emulatorLabel(retro32, listOf(duck, retro, retro32)))
        assertEquals("com.example.emu", Emulation.emulatorLabel("com.example.emu", listOf("com.example.emu")))
    }

    @Test
    fun aGamesRunnerIsSetAndCleared() {
        val choices = EmulatorChoices().withRunner("gamenative:STEAM:1", "com.winlator.cmod")
        assertEquals(mapOf("gamenative:STEAM:1" to "com.winlator.cmod"), choices.runners)
        assertEquals(emptyMap<String, String>(), choices.withRunner("gamenative:STEAM:1", null).runners)
    }
}
