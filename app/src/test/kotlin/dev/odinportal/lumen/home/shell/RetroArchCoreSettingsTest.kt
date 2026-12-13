package dev.odinportal.lumen.home.shell

import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.EmulatorChoices
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.screens.SettingsGroup
import dev.odinportal.lumen.home.screens.SettingsKeys
import dev.odinportal.lumen.home.screens.changedSettings
import dev.odinportal.lumen.home.screens.coreItems
import dev.odinportal.lumen.home.screens.coresFor
import dev.odinportal.lumen.home.screens.resetLumenSettings
import dev.odinportal.lumen.home.screens.settingsGroupOf
import dev.odinportal.lumen.home.screens.settingsSectionOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Settings > Games > Emulators > <system> core and Game options > Core…, through backup and reset. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RetroArchCoreSettingsTest {
    private val duck = "com.github.stenzek.duckstation"
    private val retro = "com.retroarch.aarch64"

    private fun TestScope.shell(): Pair<FakeShell, ShellController> {
        val shell = FakeShell(games = (1..3).map { fakeGame(it) }, scope = backgroundScope)
        return shell to ShellController(shell.deps, startWithOnboarding = false)
    }

    @Test
    fun aCoreRowForEachSystemRetroArchPlaysWithMoreThanOneCoreStartingOnDefault() {
        val picked = mutableListOf<Pair<String, String?>>()
        val items = coreItems(
            installed = mapOf(
                "nes" to listOf(retro),
                "psx" to listOf(duck, retro),
                "ps2" to listOf("xyz.aethersx2.android"),
                "dreamcast" to listOf(retro),
                "snes" to emptyList(),
            ),
            systemCores = emptyMap(),
        ) { system, core -> picked += system to core }
        // PS2 has no RetroArch, Dreamcast only one core, SNES nothing installed
        assertEquals(listOf(SettingsKeys.core("nes"), SettingsKeys.core("psx")), items.map { it.key })

        val nes = items.first()
        assertEquals("NES core", nes.label)
        assertEquals(listOf("Default (FCEUmm)", "Mesen", "Nestopia", "QuickNES"), nes.options)
        assertEquals(0, nes.selected)
        nes.onSelect(1)
        nes.onSelect(0)
        assertEquals(listOf("nes" to "mesen", "nes" to null), picked)

        val chosen = coreItems(mapOf("nes" to listOf(retro)), mapOf("nes" to "nestopia")) { _, _ -> }.single()
        assertEquals(2, chosen.selected)
        // a core the system doesn't offer shows as Default
        val gone = coreItems(mapOf("nes" to listOf(retro)), mapOf("nes" to "snes9x")) { _, _ -> }.single()
        assertEquals(0, gone.selected)
    }

    @Test
    fun theCoreRowsLiveUnderEmulatorsAndAChoiceCountsAsChanged() {
        assertEquals(SettingsGroup.GAMES, settingsGroupOf(SettingsKeys.core("nes")))
        assertEquals("Emulators", settingsSectionOf(SettingsKeys.core("nes")))
        val d = ShellPreferenceDefaults
        val changed = changedSettings(
            UiSettings(), null, d.SWAP_CONFIRM_BACK, d.INTERFACE_SOUNDS, d.SOUND_VOLUME, d.TRAILER_SOUND, null, d.GAME_SONGS,
            d.SONGS_WITHOUT_TRAILERS, d.MUSIC_VOLUME, d.SPOTLIGHT_ORDER, d.BATTERY_SAVER, d.REFRESH_POLICY, d.HOME_MODE,
            systemCores = mapOf("nes" to "mesen"),
        )
        assertEquals(setOf(SettingsKeys.core("nes")), changed)
    }

    @Test
    fun choosingACoreSavesItAndRescansAndUseForAllMovesItToTheSystem() = runTest {
        val (shell, controller) = shell()
        val rom = fakeGame(1, GameSource.EMULATION).copy(launchExtras = mapOf(Emulation.EXTRA_SYSTEM to "nes"))
        val before = shell.library.refreshCount
        controller.setSystemCore("nes", "mesen")
        controller.setGameCore(rom, "nestopia")
        runCurrent()
        assertEquals(EmulatorChoices(systemCores = mapOf("nes" to "mesen"), gameCores = mapOf("g1" to "nestopia")), shell.library.emulators.value)
        assertTrue(shell.library.refreshCount >= before + 2)

        controller.useGameCoreForSystem(rom, "nestopia")
        runCurrent()
        assertEquals(EmulatorChoices(systemCores = mapOf("nes" to "nestopia")), shell.library.emulators.value)

        controller.setSystemCore("nes", null)
        runCurrent()
        assertEquals(EmulatorChoices(), shell.library.emulators.value)
    }

    @Test
    fun backupCarriesTheCoresAndResetPutsSystemsBackOnDefaultButKeepsEachGamesOwn() = runTest {
        val (shell, controller) = shell()
        val choices = EmulatorChoices(systemCores = mapOf("nes" to "mesen"), gameCores = mapOf("g2" to "nestopia"))
        shell.library.emulators.value = choices
        val text = controller.currentBackup().toJson()
        shell.library.emulators.value = EmulatorChoices()
        controller.applyBackup(SettingsBackup.fromJson(text, controller.currentBackup()))
        runCurrent()
        assertEquals(choices, shell.library.emulators.value)

        // a backup from before cores keeps the ones set now
        assertEquals(choices, SettingsBackup.fromJson("""{"lumenBackup":1,"emulators":{"systems":{}}}""", controller.currentBackup()).emulators)

        resetLumenSettings(controller)
        runCurrent()
        assertEquals(EmulatorChoices(gameCores = mapOf("g2" to "nestopia")), shell.library.emulators.value)
    }

    @Test
    fun gameOptionsOffersCoresOnlyForARomInRetroArch() {
        fun rom(pkg: String, system: String) = fakeGame(1, GameSource.EMULATION).copy(packageName = pkg, launchExtras = mapOf(Emulation.EXTRA_SYSTEM to system))
        assertEquals(listOf("fceumm", "mesen", "nestopia", "quicknes"), coresFor(rom(retro, "nes")))
        assertTrue(coresFor(rom(duck, "psx")).isEmpty())
        assertTrue(coresFor(rom(retro, "dreamcast")).isEmpty())
        assertTrue(coresFor(fakeGame(1).copy(packageName = retro)).isEmpty())
    }
}
