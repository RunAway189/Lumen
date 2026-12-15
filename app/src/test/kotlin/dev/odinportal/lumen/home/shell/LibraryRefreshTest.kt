package dev.odinportal.lumen.home.shell

import android.app.Application
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A return to Lumen always looks at the library again (user, 2026-12-15: new games showed only after Lumen was closed). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LibraryRefreshTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val shell = FakeShell(games = listOf(fakeGame(1)), scope = scope)
    private val controller = ShellController(shell.deps, startWithOnboarding = false)

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun aTrailerBeingDownloadedHoldsNoRefresh() {
        shell.metadata.artGate = CompletableDeferred()
        val before = shell.library.refreshCount
        controller.refreshLibrary()
        controller.refreshLibrary()
        assertEquals(before + 2, shell.library.refreshCount)
    }

    @Test
    fun aReturnDuringARefreshLooksOnceMore() {
        val gate = CompletableDeferred<Unit>()
        shell.library.refreshGate = gate
        val before = shell.library.refreshCount
        repeat(3) { controller.refreshLibrary() }
        assertEquals(before + 1, shell.library.refreshCount)
        gate.complete(Unit)
        assertEquals(before + 2, shell.library.refreshCount)
    }
}
