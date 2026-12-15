package dev.odinportal.lumen.home.shell

import android.app.Application
import android.os.Looper
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.library.RomFiles
import dev.odinportal.lumen.core.romm.RomMCopy
import dev.odinportal.lumen.core.romm.RomMState
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Delete a ROM from this device, from the RomM server or from both (user, 2026-12-14): always asked, twice for the server. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DeleteRomTest {
    private class FakeRomM : RomMPort {
        override val state = MutableStateFlow(RomMState(loaded = true, address = "https://romm.example"))
        val deleted = mutableListOf<RomMCopy>()
        var problem: String? = null
        override suspend fun connect(address: String, username: String, secret: String): String? = null
        override suspend fun disconnect() = Unit
        override suspend fun download(game: GameEntry): String? = null
        override suspend fun delete(copy: RomMCopy): String? = problem.also { if (it == null) deleted += copy }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val game = fakeGame(1, GameSource.EMULATION).copy(
        installState = InstallState.INSTALLED, launchExtras = mapOf("system" to "psx", "document_id" to "SD:ROMs/psx/Crash.cue"),
    )
    private val copy = RomMCopy(7, "Crash.cue", 500_000_000L)
    private val romm = FakeRomM()
    private val shell = FakeShell(games = listOf(game), scope = scope, romm = romm)
    private val controller = ShellController(shell.deps, startWithOnboarding = false)

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(0))

    private fun answer(yes: Boolean) {
        assertFalse("the safe answer is the first", controller.dialog!!.onYesButton)
        controller.tapDialogAnswer(yes)
        idle()
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun fromThisDeviceSaysWhatGoesAndLeavesTheServerAlone() {
        shell.library.romFiles = RomFiles(4, 650_000_000L)
        controller.askDelete(game, here = true, server = null, onServer = copy)
        idle()
        assertEquals("Delete from this device?", controller.dialog?.title)
        assertTrue(controller.dialog!!.body, controller.dialog!!.body.startsWith("Crash.cue and 3 more files ("))
        assertTrue(controller.dialog!!.body.endsWith("It stays on your RomM server, to download again."))
        answer(yes = true)
        assertNull(controller.dialog)
        assertEquals(listOf(game.id), shell.library.deletedRoms)
        assertTrue(romm.deleted.isEmpty())
        assertEquals("Deleted", controller.notice?.body)
    }

    @Test
    fun keepItAndBackDeleteNothing() {
        controller.askDelete(game, here = true, server = null)
        idle()
        assertTrue(controller.dialog!!.body.endsWith("This may be your only copy."))
        answer(yes = false)
        controller.askDelete(game, here = true, server = copy)
        idle()
        controller.onAction(InputAction.BACK, isRepeat = false)
        idle()
        assertTrue(shell.library.deletedRoms.isEmpty())
        assertTrue(romm.deleted.isEmpty())
    }

    @Test
    fun theServerIsAskedForTwiceAndTheCopyHereStays() {
        controller.askDelete(game, here = false, server = copy)
        idle()
        assertEquals("Delete from RomM?", controller.dialog?.title)
        answer(yes = true)
        assertEquals("Delete it for good?", controller.dialog?.title)
        assertTrue(romm.deleted.isEmpty())
        answer(yes = false)
        assertTrue(romm.deleted.isEmpty())

        controller.askDelete(game, here = false, server = copy)
        idle()
        answer(yes = true)
        answer(yes = true)
        assertEquals(listOf(copy), romm.deleted)
        assertTrue(shell.library.deletedRoms.isEmpty())
    }

    @Test
    fun fromBothGoesFromBoth() {
        controller.askDelete(game, here = true, server = copy)
        idle()
        assertEquals("Delete from both?", controller.dialog?.title)
        answer(yes = true)
        answer(yes = true)
        assertEquals(listOf(copy), romm.deleted)
        assertEquals(listOf(game.id), shell.library.deletedRoms)
    }

    /** The server refused or didn't answer: the copy here is the one left, so it stays. */
    @Test
    fun theCopyHereStaysWhenTheServerRefuses() {
        romm.problem = "Your RomM sign-in can't delete games."
        controller.askDelete(game, here = true, server = copy)
        idle()
        answer(yes = true)
        answer(yes = true)
        assertTrue(shell.library.deletedRoms.isEmpty())
        assertEquals("Couldn't delete from RomM", controller.notice?.title)
        assertEquals("Your RomM sign-in can't delete games.", controller.notice?.body)
    }

    @Test
    fun aFileLumenMayNotDeleteIsSaid() {
        shell.library.canDeleteRoms = false
        controller.askDelete(game, here = true, server = null)
        idle()
        answer(yes = true)
        assertEquals("Couldn't delete the file", controller.notice?.title)
    }
}
