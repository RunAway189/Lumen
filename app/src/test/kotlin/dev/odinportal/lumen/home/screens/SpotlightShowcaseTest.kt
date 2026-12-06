package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SpotlightShowcaseTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val now = System.currentTimeMillis()
        val games = (1..5).map { fakeGame(it).copy(lastPlayedAtMillis = now - it * 3_600_000L, totalPlayMillis = 600_000L) }
        shell = FakeShell(games = games, scope = scope)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { shell.preferences.swapConfirmBack.value })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        router.reset()
        scope.cancel()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    private fun focusCard(card: SpotlightCard) {
        repeat(SpotlightCard.entries.size) {
            if (runCatching { compose.onNodeWithTag(HomeKeys.card(card.key)).assertIsFocused() }.isSuccess) return
            press(KeyEvent.KEYCODE_DPAD_LEFT)
        }
        compose.onNodeWithTag(HomeKeys.card(card.key)).assertIsFocused()
    }

    /** Selene's CardShowcase: Down goes into a card's pictures, Left / Right pick one, Up goes back to the card. */
    @Test
    fun downFromACardGoesIntoItsPictures() {
        focusCard(SpotlightCard.ACTIVITY)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(HomeKeys.pic(SpotlightCard.ACTIVITY, 0)).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(HomeKeys.pic(SpotlightCard.ACTIVITY, 1)).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(HomeKeys.pic(SpotlightCard.ACTIVITY, 1)).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(HomeKeys.card(SpotlightCard.ACTIVITY.key)).assertIsFocused()
    }

    /** The games played last, newest first: A shows the game on Spotlight. */
    @Test
    fun anActivityPictureShowsItsGameInTheRow() {
        focusCard(SpotlightCard.ACTIVITY)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithTag("tile:g2").assertIsFocused()
    }

    @Test
    fun aCardWithNoPicturesKeepsTheFocusOnDown() {
        // no captures in the tests: the Captures card has no pictures
        focusCard(SpotlightCard.CAPTURES)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(HomeKeys.card(SpotlightCard.CAPTURES.key)).assertIsFocused()
        assertEquals(emptyList<ShowcaseEntry>(), showcaseEntries(SpotlightCard.CAPTURES, emptyList(), 4, NoActions))
    }

    /** AGENTS.md §1a: a card is its name and numbers; what A does is in the hint bar, not repeated on it. */
    @Test
    fun activityCardShowsItsNumbersWithoutFillerOrItsAction() {
        focusCard(SpotlightCard.ACTIVITY)
        compose.onNodeWithText("PLAYED THIS WEEK").assertExists()
        compose.onAllNodesWithText("Every game", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("Open your activity").assertCountEquals(0)
    }

    /** The cards say only what's new: no loading lines, no explanations of the screen behind them. */
    @Test
    fun cardsWithNothingToReportHaveNoLine() {
        val activity = dev.odinportal.lumen.core.session.PlayActivity.EMPTY
        assertEquals("", cardInfo(SpotlightCard.ACTIVITY, emptyList(), activity).about)
        assertEquals("", cardInfo(SpotlightCard.CAPTURES, emptyList(), activity, captures = dev.odinportal.lumen.home.media.CaptureState.Loading).about)
        assertEquals("", storeInfo(null, 0).about)
    }

    private object NoActions : ShowcaseActions {
        override fun showGame(gameId: String) = Unit
        override fun openCapture(uri: String) = Unit
        override fun surprise(gameId: String) = Unit
        override fun openUrl(url: String) = Unit
        override fun openStoreGame(store: String, id: String) = Unit
    }
}
