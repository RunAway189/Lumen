package dev.odinportal.lumen.home.screens

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.settings.MediaConsent
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Game options' stats under the cover (QA 2026-12-05: "LAST PL…" and "Tod…"): in the 300-su column the captions and values
 * show whole, one stat under the other when they don't fit side by side. Real text layout (native graphics).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w840dp-h480dp-land-369dpi")
class GameOptionsStatsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope

    @After
    fun tearDown() = scope.cancel()

    private fun layout(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val node = compose.onNodeWithText(text).fetchSemanticsNode()
        assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results))
        return results.single()
    }

    @Test
    fun theStatsUnderTheCoverShowWhole() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val game = fakeGame(1, GameSource.GAMENATIVE).copy(
            id = "gamenative:STEAM:620",
            installState = InstallState.NOT_INSTALLED,
            totalPlayMillis = 20_000L,
            lastPlayedAtMillis = System.currentTimeMillis() - 60_000L,
        )
        val shell = FakeShell(games = listOf(game), scope = scope)
        shell.mediaStorage.state.value = MediaDownloads(consent = MediaConsent.ALLOWED)
        val controller = ShellController(shell.deps, startWithOnboarding = false)
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.runOnUiThread { controller.navigate(Destination.GameOptions(game.id)) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_500L)
        compose.waitForIdle()
        val playtime = formatPlaytime(game.totalPlayMillis)
        val last = formatLastPlayed(game.lastPlayedAtMillis)
        listOf("PLAYTIME", "LAST PLAYED", playtime, last).forEach { text ->
            val result = layout(text)
            assertFalse("\"$text\" is cut short", result.isLineEllipsized(0))
        }
    }
}
