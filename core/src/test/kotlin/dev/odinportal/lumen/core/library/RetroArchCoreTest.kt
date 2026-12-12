package dev.odinportal.lumen.core.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The RetroArch core a ROM plays with: its own pick, then its system's, then the system's default. */
class RetroArchCoreTest {
    private val nes = Emulation.system("nes")!!
    private val psx = Emulation.system("psx")!!
    private val retro = "com.retroarch.aarch64"

    @Test
    fun eachSystemsDefaultCoreIsTheOneItAlwaysStartedWith() {
        Emulation.systems.forEach { system ->
            val started = system.emulators.firstNotNullOfOrNull { (it as? EmulatorLaunch.RetroArch)?.core }
            assertEquals(system.id, started, Emulation.coresOf(system).firstOrNull())
            assertEquals(system.id, Emulation.coresOf(system).distinct(), Emulation.coresOf(system))
        }
        assertEquals(listOf("fceumm", "mesen", "nestopia", "quicknes"), Emulation.coresOf(nes))
        assertEquals(listOf("fbneo", "mame2003_plus", "mame2010"), Emulation.coresOf(Emulation.system("arcade")!!))
        // a system RetroArch doesn't play has none
        assertTrue(Emulation.coresOf(Emulation.system("ps2")!!).isEmpty())
    }

    @Test
    fun theGamesCoreComesBeforeTheSystemsAndTheSystemsBeforeTheDefault() {
        assertEquals("fceumm", Emulation.resolveCore(nes))
        assertEquals("mesen", Emulation.resolveCore(nes, systemChoice = "mesen"))
        assertEquals("nestopia", Emulation.resolveCore(nes, gameChoice = "nestopia", systemChoice = "mesen"))
    }

    @Test
    fun aCoreTheSystemDoesntOfferIsPassedOver() {
        assertEquals("fceumm", Emulation.resolveCore(nes, gameChoice = "snes9x"))
        assertEquals("mesen", Emulation.resolveCore(nes, gameChoice = "gone", systemChoice = "mesen"))
        assertNull(Emulation.resolveCore(Emulation.system("ps2")!!, gameChoice = "mesen"))
    }

    @Test
    fun onlyRetroArchTakesTheCoreAndOnlyOneItsSystemOffers() {
        val retroArch = EmulatorLaunch.RetroArch(retro, "fceumm")
        assertEquals(EmulatorLaunch.RetroArch(retro, "mesen"), Emulation.withCore(retroArch, nes, "mesen"))
        assertSame(retroArch, Emulation.withCore(retroArch, nes, "swanstation"))
        assertSame(retroArch, Emulation.withCore(retroArch, nes, null))
        val duck = psx.emulators.first()
        assertSame(duck, Emulation.withCore(duck, psx, "mednafen_psx_hw"))
    }

    @Test
    fun coresHaveNamesForPlayers() {
        assertEquals("Mesen", Emulation.coreName("mesen"))
        assertEquals("MAME 2003-Plus", Emulation.coreName("mame2003_plus"))
        assertEquals("Beetle PSX HW", Emulation.coreName("mednafen_psx_hw"))
        // every core offered has a name of its own (bsnes is called bsnes)
        Emulation.systems.flatMap(Emulation::coresOf).filterNot { it == "bsnes" }.forEach { assertFalse(it, Emulation.coreName(it) == it) }
        // one Lumen doesn't know keeps its libretro name
        assertEquals("some_core", Emulation.coreName("some_core"))
    }

    @Test
    fun retroArchBuildsAreKnown() {
        assertTrue(Emulation.isRetroArch(retro))
        assertTrue(Emulation.isRetroArch("com.retroarch"))
        assertFalse(Emulation.isRetroArch("com.github.stenzek.duckstation"))
        assertFalse(Emulation.isRetroArch(null))
    }

    @Test
    fun coreChoicesAreSetPerSystemAndPerGameAndUseForAllMovesTheGamesToItsSystem() {
        val choices = EmulatorChoices()
            .withSystemCore("nes", "mesen")
            .withGameCore("rom:nes:a", "nestopia")
        assertEquals(mapOf("nes" to "mesen"), choices.systemCores)
        assertEquals(mapOf("rom:nes:a" to "nestopia"), choices.gameCores)

        val forAll = choices.withSystemCoreFromGame("rom:nes:a", "nes", "nestopia")
        assertEquals(mapOf("nes" to "nestopia"), forAll.systemCores)
        assertTrue(forAll.gameCores.isEmpty())

        val cleared = choices.withSystemCore("nes", null).withGameCore("rom:nes:a", null)
        assertEquals(EmulatorChoices(), cleared)
    }

    @Test
    fun coreChoicesSurviveThePreferenceEncoding() {
        val cores = mapOf("snes" to "mesen-s", "rom:arcade:primary:ROMs/mame/sf2.zip" to "mame2003_plus")
        assertEquals(cores, EmulatorChoices.decode(EmulatorChoices.encode(cores)))
    }
}
