package dev.odinportal.lumen.home.shell

import android.app.Application
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.odinportal.lumen.core.session.EndedSession
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.ui.SESSION_CARD_TAG
import dev.odinportal.lumen.home.ui.sessionDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SessionCardTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = (1..3).map { fakeGame(it) }, scope = scope)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun theLongestSessionJustClosedShowsSelenesCard() {
        compose.runOnUiThread { controller.showSessionEnded(listOf(EndedSession("g1", 30_000), EndedSession("g2", 5_040_000))) }
        compose.waitForIdle()

        compose.onNodeWithTag(SESSION_CARD_TAG).assertExists()
        compose.onNodeWithText("Session ended").assertExists()
        compose.onNode(hasText("Game 2") and hasAnyAncestor(hasTestTag(SESSION_CARD_TAG))).assertExists()
        compose.onNodeWithText("1 h 24 min").assertExists()
        assertEquals("g2", controller.sessionCard?.gameId)
    }

    @Test
    fun aGameNoLongerInTheLibraryShowsNothing() {
        compose.runOnUiThread { controller.showSessionEnded(listOf(EndedSession("gone", 60_000))) }
        compose.mainClock.advanceTimeBy(6_000)
        compose.waitForIdle()
        assertNull(controller.sessionCard)
    }

    @Test
    fun durationsReadLikeSelenes() {
        assertEquals("Under 1 min", sessionDuration(59))
        assertEquals("1 min", sessionDuration(60))
        assertEquals("42 min", sessionDuration(42 * 60))
        assertEquals("2 h", sessionDuration(7_200))
        assertEquals("1 h 5 min", sessionDuration(3_900))
    }
}
