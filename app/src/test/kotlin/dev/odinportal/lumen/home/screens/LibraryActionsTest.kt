package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.RefreshReport
import dev.odinportal.lumen.core.library.SourceRefreshResult
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class LibraryActionsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    private val folderUri = "content://com.android.externalstorage.documents/tree/primary%3AGameNative%2FFrontend"

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    @After
    fun tearDown() {
        if (::router.isInitialized) router.reset()
        scope.cancel()
    }

    private fun start(games: List<GameEntry> = (1..6).map { fakeGame(it) }, destination: Destination? = null) {
        shell = FakeShell(games = games, scope = scope)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        if (destination != null) controller.navigate(destination)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    private fun scrollTo(key: String) {
        compose.showSettingsRow(key)
    }

    private fun game(id: String): GameEntry = shell.library.all().first { it.id == id }

    @Test
    fun favouritesLeadTheSpotlightRow() {
        start(games = (1..6).map { fakeGame(it) }.map { if (it.id == "g4") it.copy(isFavourite = true) else it })
        // Spotlight opens on the first game: the favourite
        compose.onNodeWithTag("tile:g4").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag("tile:g1").assertIsFocused()
    }

    @Test
    fun detailsGameOptionsPillOpensGameOptions() {
        start(destination = Destination.Details("g2"))
        compose.onNodeWithTag(DetailsKeys.PLAY).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(DetailsKeys.OPTIONS).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.GameOptions("g2"), controller.navigator.current.destination)
        assertTrue(shell.launcher.launched.isEmpty())
    }

    @Test
    fun hiddenGamesListUnhides() {
        start(
            games = (1..4).map { fakeGame(it) }.map { if (it.id == "g3") it.copy(isHidden = true) else it },
            destination = Destination.Settings,
        )
        scrollTo(SettingsKeys.HIDDEN_GAMES)
        compose.onNodeWithTag(SettingsKeys.HIDDEN_GAMES).performClick()
        compose.waitForIdle()
        assertEquals(Destination.HiddenGames, controller.navigator.current.destination)
        compose.onNodeWithTag("hidden:g3").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(game("g3").isHidden)
        assertTrue(shell.library.games.value.any { it.id == "g3" })
        compose.onNodeWithText("No hidden games").assertExists()
    }

    @Test
    fun aRemovedGameIsPutBackFromHiddenGames() {
        start(
            games = (1..4).map { fakeGame(it) }.map {
                when (it.id) {
                    "g2" -> it.copy(isHidden = true)
                    "g3" -> it.copy(isRemoved = true, isFavourite = true)
                    else -> it
                }
            },
            destination = Destination.Settings,
        )
        scrollTo(SettingsKeys.HIDDEN_GAMES)
        // the row counts both
        compose.onNode(hasText("2") and hasAnyAncestor(hasTestTag(SettingsKeys.HIDDEN_GAMES)), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(SettingsKeys.HIDDEN_GAMES).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("REMOVED FROM LIBRARY").assertExists()
        compose.onNodeWithTag("hidden:g2").assertIsFocused()

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("removed:g3").assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(game("g3").isRemoved)
        assertTrue("its favourite came back with it", game("g3").isFavourite)
        assertTrue(shell.library.games.value.any { it.id == "g3" })
        assertTrue("the hidden game stays hidden", game("g2").isHidden)
        compose.onNodeWithText("REMOVED FROM LIBRARY").assertDoesNotExist()
    }

    @Test
    fun systemStatusShowsPerSourceRefreshErrors() {
        start(destination = Destination.Capabilities)
        shell.library.report.value = RefreshReport(
            finishedAtMillis = 0L,
            results = listOf(
                SourceRefreshResult(GameSource.ANDROID_NATIVE, 6, null),
                SourceRefreshResult(GameSource.GAMENATIVE, 0, "Folder access was revoked"),
            ),
        )
        compose.waitForIdle()
        compose.onNode(hasScrollToKeyAction()).performScrollToKey("library:GAMENATIVE")
        compose.waitForIdle()
        compose.onNodeWithText("Folder access was revoked").assertExists()
        compose.onNodeWithText("Failed").assertExists()
        compose.onNodeWithText("OK").assertExists()
    }

    @Test
    fun folderLabelReadsTheTreeDocumentId() {
        assertEquals("GameNative/Frontend", treeFolderLabel(folderUri))
        assertEquals("Internal storage", treeFolderLabel("content://com.android.externalstorage.documents/tree/primary%3A"))
        assertEquals("1A2B-3C4D", treeFolderLabel("content://com.android.externalstorage.documents/tree/1A2B-3C4D%3A"))
    }
}
