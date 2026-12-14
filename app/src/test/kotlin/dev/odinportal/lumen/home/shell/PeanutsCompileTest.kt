package dev.odinportal.lumen.home.shell

import android.app.Application
import android.os.Looper
import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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

/** Play suggests Peanuts Native for a Switch dump it can compile (user, 2026-12-14). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PeanutsCompileTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val eden = "dev.eden.eden_emulator"

    private fun switch(index: Int, app: String, document: String) = fakeGame(index, GameSource.EMULATION).copy(
        packageName = app, installState = InstallState.INSTALLED, launchExtras = mapOf("system" to "switch", "document_id" to document),
    )

    private val dump = switch(1, eden, "SD:ROMs/switch/Donkey Kong Country Returns HD [01009D901BC56000] [v65536].xci")
    private val compiled = switch(2, Emulation.PEANUTS_NATIVE, "SD:Peanuts Native/01009D901BC56000/Donkey Kong Country Returns HD.nup")
    private val unlisted = switch(3, eden, "SD:ROMs/switch/Other [0100AAAAAAAAA000].nsp")

    private fun shell(vararg games: GameEntry, peanuts: Boolean = true): Pair<FakeShell, ShellController> {
        val shell = FakeShell(games = games.toList(), scope = scope)
        shell.library.installedEmulatorsBySystem["switch"] = if (peanuts) listOf(eden, Emulation.PEANUTS_NATIVE) else listOf(eden)
        return shell to ShellController(shell.deps, startWithOnboarding = false)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(0))

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun playSuggestsPeanutsAndOpensIt() {
        val (shell, controller) = shell(dump)
        controller.launch(dump)
        idle()
        assertEquals("Compile in Peanuts Native?", controller.dialog?.title)
        assertTrue(shell.launcher.launched.isEmpty())
        controller.tapDialogAnswer(yes = true)
        idle()
        assertNull(controller.dialog)
        assertEquals(listOf(Emulation.PEANUTS_NATIVE), shell.systemActions.openedApps)
        assertTrue(shell.launcher.launched.isEmpty())
    }

    @Test
    fun theOtherAnswerPlaysTheDumpAndAsksAgainUnlessToldNotTo() {
        val (shell, controller) = shell(dump)
        controller.launch(dump)
        assertEquals("Play in Eden", controller.dialog?.noLabel)
        controller.tapDialogAnswer(yes = false)
        idle()
        assertEquals(listOf(dump.id), shell.launcher.launched.map { it.id })
        assertTrue(shell.deps.preferences.peanutsDeclined.value.isEmpty())

        val (again, second) = shell(dump)
        second.launch(dump)
        second.tapDialogSwitch(0)
        second.tapDialogAnswer(yes = false)
        idle()
        assertEquals(listOf(dump.id), again.deps.preferences.peanutsDeclined.value)
        assertEquals(listOf(dump.id), again.launcher.launched.map { it.id })
    }

    @Test
    fun aDeclinedGameStartsAtOnceAndStaysInTheOptions() {
        val (shell, controller) = shell(dump)
        shell.deps.preferences.setPeanutsDeclined(listOf(dump.id))
        controller.launch(dump)
        idle()
        assertNull(controller.dialog)
        assertEquals(listOf(dump.id), shell.launcher.launched.map { it.id })
        assertTrue(controller.canCompileInPeanuts(dump))
    }

    @Test
    fun backLeavesTheQuestionWithoutPlaying() {
        val (shell, controller) = shell(dump)
        controller.launch(dump)
        controller.onAction(InputAction.BACK, isRepeat = false)
        idle()
        assertNull(controller.dialog)
        assertTrue(shell.launcher.launched.isEmpty())
        assertTrue(shell.systemActions.openedApps.isEmpty())
    }

    @Test
    fun nothingIsAskedForAnUnlistedGameOrWithoutPeanutsOrOnceCompiled() {
        val (_, unknown) = shell(unlisted)
        unknown.launch(unlisted)
        assertNull(unknown.dialog)
        assertTrue(unknown.canCompileInPeanuts(unlisted))

        val (_, without) = shell(dump, peanuts = false)
        without.launch(dump)
        assertNull(without.dialog)
        assertFalse(without.canCompileInPeanuts(dump))

        val (_, both) = shell(dump, compiled)
        both.launch(dump)
        assertNull(both.dialog)
        assertFalse(both.canCompileInPeanuts(dump))
    }

    @Test
    fun thePeanutsVersionIsDeletedInPeanuts() {
        val (shell, controller) = shell(dump, compiled)
        controller.askDeleteCompiled()
        controller.tapDialogAnswer(yes = true)
        assertEquals(listOf(Emulation.PEANUTS_NATIVE), shell.systemActions.openedApps)
        assertTrue(shell.library.deletedRoms.isEmpty())
    }
}
