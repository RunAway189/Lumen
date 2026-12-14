package dev.odinportal.lumen.home.shell

import android.app.Application
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.romm.RomMApi
import dev.odinportal.lumen.core.romm.RomMState
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A RomM game's download on its Install button (user, 2026-12-14: nothing showed while 13 GB came down). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RomMDownloadTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private class FakeRomM : RomMPort {
        override val state = MutableStateFlow(RomMState(loaded = true))
        val asked = mutableListOf<String>()
        var stopped = 0
        var end = CompletableDeferred<String?>()
        override suspend fun connect(address: String, username: String, secret: String): String? = null
        override suspend fun disconnect() = Unit
        override suspend fun download(game: GameEntry): String? {
            asked += game.id
            state.value = state.value.copy(downloading = game.title, progress = 0f)
            return try {
                end.await()
            } catch (e: CancellationException) {
                stopped++
                throw e
            } finally {
                state.value = state.value.copy(downloading = null, progress = 0f)
            }
        }

        fun at(progress: Float) {
            state.value = state.value.copy(progress = progress)
        }
    }

    private fun game(index: Int) = fakeGame(index, GameSource.EMULATION).copy(
        installState = InstallState.NOT_INSTALLED,
        launchExtras = mapOf("system" to "switch", RomMApi.EXTRA_ROM_ID to "$index", RomMApi.EXTRA_FILE to "Game $index.xci"),
    )

    private val romm = FakeRomM()
    private val shell = FakeShell(games = listOf(game(1), game(2)), scope = scope, romm = romm)
    private val controller = ShellController(shell.deps, startWithOnboarding = false)

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun theButtonShowsHowFarTheGamesOwnDownloadIs() {
        assertNull(controller.downloadLabel(game(1)))
        controller.launch(game(1))
        assertEquals("0%", controller.downloadLabel(game(1)))
        romm.at(0.427f)
        assertEquals("42%", controller.downloadLabel(game(1)))
        assertEquals(0.42f, controller.downloadProgress("g1"))
        assertNull(controller.downloadProgress("g2"))
        assertNull("another game's button stays Install", controller.downloadLabel(game(2)))

        controller.launch(game(2))
        assertEquals("one at a time", listOf("g1"), romm.asked)
        assertNull(controller.dialog)
    }

    @Test
    fun pressingTheButtonAgainAsksToStopTheDownload() {
        controller.launch(game(1))
        romm.at(0.5f)
        controller.launch(game(1))
        assertNotNull(controller.dialog)
        controller.tapDialogAnswer(false)
        assertEquals("50%", controller.downloadLabel(game(1)))
        assertEquals(0, romm.stopped)

        controller.launch(game(1))
        controller.tapDialogAnswer(true)
        assertEquals(1, romm.stopped)
        assertNull(controller.downloadLabel(game(1)))

        romm.end = CompletableDeferred()
        controller.launch(game(1))
        assertEquals("it can be started again", listOf("g1", "g1"), romm.asked)
    }

    @Test
    fun aDownloadedGameIsNotOfferedAgainBeforeTheLibraryFindsIt() {
        controller.launch(game(1))
        romm.end.complete(null)
        assertEquals("100%", controller.downloadLabel(game(1)))
        controller.launch(game(1))
        assertEquals(listOf("g1"), romm.asked)
        assertNull(controller.dialog)

        shell.library.replaceAll(listOf(game(2)))
        assertNull(controller.downloadLabel(game(1)))
    }

    @Test
    fun aFailedDownloadSaysWhy() {
        controller.launch(game(1))
        romm.end.complete("The download stopped before the end.")
        assertNull(controller.downloadLabel(game(1)))
        // the notices go one after the other, a moment apart
        val until = System.nanoTime() + 5_000_000_000
        while (controller.notice?.body != "The download stopped before the end." && System.nanoTime() < until) Thread.sleep(20)
        assertEquals("The download stopped before the end.", controller.notice?.body)
    }
}
