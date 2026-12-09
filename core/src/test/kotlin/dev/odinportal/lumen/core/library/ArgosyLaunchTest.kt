package dev.odinportal.lumen.core.library

import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Games started through Argosy, RomM's Android app, so it syncs their saves with RomM (issue #9). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ArgosyLaunchTest {
    private val argosy = EmulatorLaunch.Argosy.packageName
    private val retro = "com.retroarch.aarch64"
    private val nes = Emulation.system("nes")!!

    @Test
    fun everySystemOffersArgosyLast() {
        Emulation.systems.forEach { system ->
            assertEquals(system.id, EmulatorLaunch.Argosy, system.emulators.last())
        }
        assertEquals("Argosy", Emulation.emulatorName(argosy))
        assertTrue("kept out of the Android tab", argosy in Emulation.emulatorPackages)
    }

    @Test
    fun argosyPlaysOnlyWhenChosenOrNothingElseIsInstalled() {
        val both = { pkg: String -> pkg == retro || pkg == argosy }
        assertEquals(retro, Emulation.resolveEmulator(nes, both)?.packageName)
        assertEquals(argosy, Emulation.resolveEmulator(nes, both, systemChoice = argosy)?.packageName)
        assertEquals(argosy, Emulation.resolveEmulator(nes, both, gameChoice = argosy, systemChoice = retro)?.packageName)
        assertEquals(argosy, Emulation.resolveEmulator(nes, { it == argosy })?.packageName)
        // chosen but uninstalled: the first installed
        assertEquals(retro, Emulation.resolveEmulator(nes, { it == retro }, systemChoice = argosy)?.packageName)
        assertNull(Emulation.resolveEmulator(nes, { false }, systemChoice = argosy))
    }

    @Test
    fun aGameStartsThroughArgosysLaunchLinkWithItsPath() {
        val intent = Emulation.intent(
            EmulatorLaunch.Argosy,
            Uri.parse("content://x/document/primary%3AROMs%2Fnes%2FContra.nes"),
            "primary:ROMs/nes/Contra (USA).nes",
            "Contra",
        )

        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(argosy, intent.`package`)
        assertNull("Argosy picks its own activity", intent.component)
        val uri = intent.data!!
        assertEquals("argosy", uri.scheme)
        assertEquals("launch", uri.host)
        assertEquals("/storage/emulated/0/ROMs/nes/Contra (USA).nes", uri.getQueryParameter("path"))
    }

    @Test
    fun theLinkKeepsPathsWithReservedCharactersWhole() {
        val path = "/storage/1234-ABCD/ROMs/snes/Tom & Jerry #1 (Europe) 100%.sfc"
        val uri = Emulation.argosyLaunchUri(path)

        assertEquals(path, uri.getQueryParameter("path"))
        assertEquals(setOf("path"), uri.queryParameterNames)
        assertTrue(uri.toString(), uri.toString().startsWith("argosy://launch?path=%2Fstorage%2F1234-ABCD"))
    }

    @Test
    fun aRomNotOnLocalStorageIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            Emulation.intent(EmulatorLaunch.Argosy, Uri.parse("content://x/document/y"), "y", "Game")
        }
    }
}
