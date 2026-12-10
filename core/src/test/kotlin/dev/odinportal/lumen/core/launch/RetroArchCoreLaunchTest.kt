package dev.odinportal.lumen.core.launch

import android.content.pm.PackageInfo
import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.EmulatorChoices
import dev.odinportal.lumen.core.library.EmulationSource
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A ROM opens RetroArch with the core picked for it: a hard-coded core that isn't installed opened a black screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RetroArchCoreLaunchTest {
    private val retro = "com.retroarch.aarch64"
    private val nes = Emulation.system("nes")!!
    private val documentId = "primary:ROMs/nes/Contra (USA).nes"

    private fun rom(core: String?) = GameEntry(
        id = "rom:nes:$documentId",
        title = "Contra",
        packageName = retro,
        component = null,
        source = GameSource.EMULATION,
        lastPlayedAtMillis = null,
        totalPlayMillis = 0,
        launchExtras = buildMap {
            put(Emulation.EXTRA_SYSTEM, "nes")
            put(Emulation.EXTRA_DOCUMENT_ID, documentId)
            put(Emulation.EXTRA_DOCUMENT_URI, "content://com.android.externalstorage.documents/document/primary%3AROMs%2Fnes%2FContra%20(USA).nes")
            put(Emulation.EXTRA_EMULATOR, retro)
            core?.let { put(Emulation.EXTRA_CORE, it) }
        },
    )

    private fun libretro(core: String?) = run {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = retro })
        LaunchIntents.build(rom(core), app.packageManager).getStringExtra("LIBRETRO")
    }

    @Test
    fun theChosenCoreIsTheOneRetroArchLoads() {
        assertEquals("/data/data/$retro/cores/mesen_libretro_android.so", libretro("mesen"))
    }

    @Test
    fun withoutAChoiceOrWithOneTheSystemDoesntOfferTheDefaultLoads() {
        assertEquals("/data/data/$retro/cores/fceumm_libretro_android.so", libretro(null))
        assertEquals("/data/data/$retro/cores/fceumm_libretro_android.so", libretro("swanstation"))
    }

    @Test
    fun discoveryGivesARetroArchRomItsCoreAndNoOtherEmulatorOne() {
        val choices = EmulatorChoices(systemCores = mapOf("nes" to "mesen"), gameCores = mapOf("rom:nes:$documentId" to "nestopia"))
        val installed = { pkg: String -> pkg == retro }
        val own = EmulationSource.entry(nes, documentId, "Contra (USA).nes", "content://x", choices, installed)
        assertEquals("nestopia", own.launchExtras[Emulation.EXTRA_CORE])
        val other = EmulationSource.entry(nes, "primary:ROMs/nes/Zelda.nes", "Zelda.nes", "content://y", choices, installed)
        assertEquals("mesen", other.launchExtras[Emulation.EXTRA_CORE])
        val plain = EmulationSource.entry(nes, "primary:ROMs/nes/Zelda.nes", "Zelda.nes", "content://y", EmulatorChoices(), installed)
        assertEquals("fceumm", plain.launchExtras[Emulation.EXTRA_CORE])

        // DuckStation plays it: no core
        val psx = Emulation.system("psx")!!
        val duck = EmulationSource.entry(psx, "primary:ROMs/psx/Crash.chd", "Crash.chd", "content://z", choices, { it == "com.github.stenzek.duckstation" })
        assertNull(duck.launchExtras[Emulation.EXTRA_CORE])
    }
}
