package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.odinportal.lumen.core.metadata.MetadataHttp
import dev.odinportal.lumen.core.news.NewsArticle
import dev.odinportal.lumen.core.news.NewsCatalog
import dev.odinportal.lumen.core.news.NewsFeed
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.nio.file.Files

/** Selene's News feeds screen (`NewsFeedsScreen.cs`): yours and the suggestions as cards. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class NewsFeedsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private var scope: CoroutineScope? = null
    private lateinit var router: InputRouter
    private lateinit var news: NewsCatalog
    private lateinit var controller: ShellController

    /** No network: every feed fails, so there are no articles. */
    private object NoNetwork : MetadataHttp {
        override suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray = throw IOException("offline")
        override suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): ByteArray =
            throw IOException("offline")
    }

    private fun start() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { this.scope = it }
        news = NewsCatalog(scope, NoNetwork, Files.createTempDirectory("news").toFile(), games = { emptyList() }, io = Dispatchers.Unconfined)
        val shell = FakeShell(games = listOf(fakeGame(1)), scope = scope, news = news)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.runOnUiThread { controller.navigate(Destination.NewsFeeds) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        if (scope != null) router.reset()
        scope?.cancel()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    @Test
    fun yoursAndTheSuggestionsShowAsCardsWithTheFirstOfYoursPicked() {
        start()
        compose.onNodeWithText("Your feeds").assertExists()
        compose.onNodeWithText("YOURS  ·  2").assertExists()
        compose.onNodeWithText("SUGGESTED").assertExists()
        compose.onNodeWithTag(newsFeedTag(0, NewsFeed.STEAM_GAMES)).assertIsSelected()
        compose.onNodeWithTag(newsFeedTag(0, NewsFeed.PC_GAMER)).assertIsNotSelected()
        compose.onNodeWithTag(newsFeedTag(0, NewsFeed.PCGAMESN)).assertDoesNotExist()
        NewsFeed.entries.forEach { compose.onNodeWithTag(newsFeedTag(1, it)).assertExists() }
        assertEquals(2, compose.onAllNodesWithText("✓ On").fetchSemanticsNodes().size)
        assertEquals(2, compose.onAllNodesWithText("Follow").fetchSemanticsNodes().size)
    }

    @Test
    fun aTurnsOneOfYoursOffAndOnInPlace() {
        start()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(newsFeedTag(0, NewsFeed.PC_GAMER)).assertIsSelected()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(NewsFeed.PC_GAMER in news.state.value.feeds)
        // it stays among yours, Off, so A brings it back
        compose.onNodeWithTag(newsFeedTag(0, NewsFeed.PC_GAMER)).assertIsSelected()
        compose.onNodeWithText("Off").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(NewsFeed.PC_GAMER in news.state.value.feeds)
    }

    @Test
    fun followingASuggestionAddsItToYours() {
        start()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(newsFeedTag(1, NewsFeed.STEAM_GAMES)).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(newsFeedTag(1, NewsFeed.ROCK_PAPER_SHOTGUN)).assertIsSelected()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(NewsFeed.ROCK_PAPER_SHOTGUN in news.state.value.feeds)
        compose.onNodeWithText("YOURS  ·  3").assertExists()
        compose.onNodeWithTag(newsFeedTag(0, NewsFeed.ROCK_PAPER_SHOTGUN)).assertExists()
        // Right stops at the row's end
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(newsFeedTag(1, NewsFeed.PCGAMESN)).assertIsSelected()
    }

    @Test
    fun xRemovesOneOfYoursAndBGoesBack() {
        start()
        press(KeyEvent.KEYCODE_BUTTON_X)
        assertFalse(NewsFeed.STEAM_GAMES in news.state.value.feeds)
        compose.onNodeWithTag(newsFeedTag(0, NewsFeed.STEAM_GAMES)).assertDoesNotExist()
        compose.onNodeWithText("YOURS  ·  1").assertExists()
        compose.onNodeWithTag(newsFeedTag(0, NewsFeed.PC_GAMER)).assertIsSelected()
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.Home, controller.navigator.current.destination)
    }

    @Test
    fun withNothingFollowedTheSuggestionsArePicked() {
        start()
        press(KeyEvent.KEYCODE_BUTTON_X)
        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("YOURS  ·  0").assertExists()
        compose.onNodeWithTag(newsFeedTag(1, NewsFeed.STEAM_GAMES)).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(newsFeedTag(1, NewsFeed.STEAM_GAMES)).assertIsSelected()
        // following one fills yours again, and the focus stays where it is
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("YOURS  ·  1").assertExists()
        compose.onNodeWithTag(newsFeedTag(1, NewsFeed.STEAM_GAMES)).assertIsSelected()
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(newsFeedTag(0, NewsFeed.STEAM_GAMES)).assertIsSelected()
    }

    @Test
    fun aFeedSaysWhatItIsAndTakesItsNewestPicture() {
        assertEquals("Patch notes and news of the games you play", newsFeedAbout(NewsFeed.STEAM_GAMES))
        assertEquals("pcgamer.com", newsFeedAbout(NewsFeed.PC_GAMER))
        assertEquals("pcgamesn.com", newsFeedAbout(NewsFeed.PCGAMESN))
        val articles = listOf(
            NewsArticle("a", "u1", "PC Gamer", null, "", 3),
            NewsArticle("b", "u2", "Hades", "https://img/game.jpg", "", 2, game = true),
            NewsArticle("c", "u3", "PC Gamer", "https://img/pcg.jpg", "", 1),
        )
        assertEquals("https://img/pcg.jpg", newsFeedPicture(NewsFeed.PC_GAMER, articles))
        assertEquals("https://img/game.jpg", newsFeedPicture(NewsFeed.STEAM_GAMES, articles))
        assertNull(newsFeedPicture(NewsFeed.PCGAMESN, articles))
    }

    @Test
    fun yoursKeepSelenesOrderAndWhatWasSwitchedOff() {
        assertEquals(
            listOf(NewsFeed.STEAM_GAMES, NewsFeed.PC_GAMER, NewsFeed.PCGAMESN),
            yourFeeds(setOf(NewsFeed.PCGAMESN, NewsFeed.STEAM_GAMES), listOf(NewsFeed.PC_GAMER)),
        )
    }
}
