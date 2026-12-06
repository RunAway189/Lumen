package dev.odinportal.lumen.home.shell

import android.app.Application
import android.os.Looper
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.ui.GameView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * D-4: Android turned Lumen's accessibility service off; Lumen turns it back on through Shizuku with no question, and asks
 * (D-3) once per start only when it can't.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ServiceLostPromptTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cover = FakeCover()
    private val game = fakeGame(1).copy(packageName = "pkg.one")
    private val shell = FakeShell(games = listOf(game), scope = scope, launchCover = cover)

    @After
    fun tearDown() = scope.cancel()

    private fun answer(action: InputAction) {
        val controller = controller
        // the question ignores A for its first moments (it opened on its own)
        shell.now += 1_000
        controller.onAction(action, isRepeat = false)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
    }

    private val controller by lazy { ShellController(shell.deps, startWithOnboarding = false) }

    @Test
    fun lumenAsksOnceWhenItComesBackAndTurnOnOpensTheServiceSettings() {
        cover.lost = true
        controller.onLumenResumed()
        assertEquals("Lumen loading screen is off", controller.dialog?.title)

        answer(InputAction.CONFIRM)
        assertNull(controller.dialog)
        assertEquals(1, cover.settingsOpened)

        controller.onLumenPaused()
        controller.onLumenResumed()
        assertNull(controller.dialog)
    }

    @Test
    fun notNowBeforeALaunchStartsTheGameAndIsNotAskedAgain() {
        cover.lost = true
        controller.launch(game)
        assertEquals("Lumen loading screen is off", controller.dialog?.title)
        assertTrue(shell.launcher.launched.isEmpty())

        answer(InputAction.BACK)
        assertEquals(listOf(game), shell.launcher.launched)
        assertNull(controller.dialog)
        controller.onLumenResumed()
        assertNull(controller.dialog)
    }

    @Test
    fun turnedBackOnThroughShizukuNothingIsAsked() {
        cover.lost = true
        cover.backOn = true
        controller.onLumenResumed()
        assertNull(controller.dialog)
        assertEquals(1, cover.turnBackOnCalls)

        // once per start: no second attempt, no loop
        controller.onLumenPaused()
        controller.onLumenResumed()
        assertEquals(1, cover.turnBackOnCalls)
        assertEquals(0, cover.settingsOpened)
    }

    @Test
    fun aLaunchFindingTheServiceOffStartsTheGameOnceItIsBack() {
        cover.lost = true
        cover.backOn = true
        controller.launch(game)
        assertNull(controller.dialog)
        assertEquals(1, cover.turnBackOnCalls)
        assertEquals(listOf(game), shell.launcher.launched)
    }

    @Test
    fun withoutShizukuTheQuestionComesOnce() {
        cover.lost = true
        cover.backOn = false
        controller.onLumenResumed()
        assertEquals(1, cover.turnBackOnCalls)
        assertEquals("Lumen loading screen is off", controller.dialog?.title)
    }

    @Test
    fun nothingIsAskedWhileTheServiceIsOn() {
        controller.onLumenResumed()
        controller.launch(game)
        assertNull(controller.dialog)
        assertEquals(listOf(game), shell.launcher.launched)
        assertEquals(0, cover.turnBackOnCalls)
    }

    private class FakeCover : LaunchCoverPort {
        var lost = false
        var asked = false
        var settingsOpened = 0
        var backOn = false
        var turnBackOnCalls = 0
        override fun canCoverGames(): Boolean = false
        override fun isTurnedOn(): Boolean = !lost
        override fun show(game: GameView, launch: () -> Boolean, onShowing: () -> Unit) {
            launch()
        }
        override fun dismissNow() = Unit
        override fun openWatchSettings(): Boolean {
            settingsOpened++
            return true
        }
        override fun serviceLost(): Boolean = lost && !asked
        override fun serviceLostAsked() {
            asked = true
        }
        override suspend fun turnBackOn(): Boolean {
            turnBackOnCalls++
            if (backOn) lost = false
            return backOn
        }
    }
}
