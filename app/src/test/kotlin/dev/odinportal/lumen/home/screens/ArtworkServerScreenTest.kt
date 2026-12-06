package dev.odinportal.lumen.home.screens

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.home.fakes.FakeMetadataRepository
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings > Look > Art > Artwork server (D-6): the row's value, entering, validating and turning off the address. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class ArtworkServerScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val withArt = mapOf("g1" to GameMetadata(gameId = "g1", coverUri = "file:///cover.png", heroUri = "file:///hero.png", logoUri = "file:///logo.png"))
        shell = FakeShell(games = (1..3).map { fakeGame(it) }, scope = scope, metadata = FakeMetadataRepository(withArt))
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
    }

    @After
    fun tearDown() {
        router.reset()
        scope.cancel()
    }

    private fun show(destination: Destination) {
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.runOnUiThread { controller.navigate(destination) }
        compose.waitForIdle()
    }

    private fun press(keyCode: Int) {
        compose.runOnUiThread {
            router.onKeyDown(keyCode)
            router.onKeyUp(keyCode)
        }
        compose.waitForIdle()
    }

    private fun rowValue(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag(SettingsKeys.ART_SERVER)))

    private fun openRow() {
        compose.showSettingsRow(SettingsKeys.ART_SERVER)
        compose.onNodeWithTag(SettingsKeys.ART_SERVER).performClick()
        compose.waitForIdle()
    }

    @Test
    fun theRowSaysOffWhenNoServerIsSet() {
        show(Destination.Settings)
        compose.showSettingsRow(SettingsKeys.ART_SERVER)
        compose.onNodeWithText("Artwork server").assertExists()
        rowValue("Off").assertExists()
    }

    @Test
    fun theRowSaysDefaultWhenTheBuildHasAServer() {
        shell.artworkKeys.artServerDefault = "https://lumen-art.me.workers.dev"
        show(Destination.Settings)
        compose.showSettingsRow(SettingsKeys.ART_SERVER)
        rowValue("Default").assertExists()
    }

    @Test
    fun savingAnAddressStoresItRefetchesGamesWithoutArtAndShowsItsHost() {
        show(Destination.Settings)
        openRow()
        assertEquals(Destination.ArtworkServer, controller.navigator.current.destination)

        compose.onNodeWithTag(ArtworkServerKeys.FIELD).performTextInput(" https://Lumen-Art.me.workers.dev/ ")
        compose.onNodeWithTag(ArtworkServerKeys.SAVE).performClick()
        compose.waitForIdle()

        assertEquals("https://lumen-art.me.workers.dev", shell.artworkKeys.server.value)
        assertEquals("g1 has all its art", listOf("g2", "g3"), shell.metadata.ingestRequests.last().toList())
        assertEquals(Destination.Settings, controller.navigator.current.destination)
        compose.showSettingsRow(SettingsKeys.ART_SERVER)
        rowValue("lumen-art.me.workers.dev").assertExists()
    }

    @Test
    fun anAddressThatIsNotHttpsIsRefused() {
        show(Destination.ArtworkServer)
        compose.onNodeWithTag(ArtworkServerKeys.FIELD).performTextInput("http://lumen-art.me.workers.dev")
        compose.onNodeWithTag(ArtworkServerKeys.SAVE).performClick()
        compose.waitForIdle()

        assertNull(shell.artworkKeys.server.value)
        assertEquals(Destination.ArtworkServer, controller.navigator.current.destination)
        compose.onNodeWithText(ART_SERVER_INVALID).assertExists()
    }

    @Test
    fun focusStartsOnPasteWhichFillsTheAddressAndMovesToSave() {
        show(Destination.ArtworkServer)
        compose.onNodeWithTag(ArtworkServerKeys.PASTE).assertIsFocused()
        compose.onNodeWithTag(ArtworkServerKeys.TURN_OFF).assertDoesNotExist()
        val context = ApplicationProvider.getApplicationContext<Application>()
        compose.runOnUiThread {
            context.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("url", " https://lumen-art.me.workers.dev\n"))
        }

        press(KeyEvent.KEYCODE_BUTTON_A)

        compose.onNodeWithTag(ArtworkServerKeys.FIELD).assertTextEquals("https://lumen-art.me.workers.dev")
        compose.onNodeWithTag(ArtworkServerKeys.SAVE).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("https://lumen-art.me.workers.dev", shell.artworkKeys.server.value)
    }

    @Test
    fun turnOffForgetsTheAddress() {
        shell.artworkKeys.server.value = "https://lumen-art.me.workers.dev"
        show(Destination.ArtworkServer)
        compose.onNodeWithTag(ArtworkServerKeys.FIELD).assertTextEquals("https://lumen-art.me.workers.dev")

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(ArtworkServerKeys.TURN_OFF).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)

        assertNull(shell.artworkKeys.server.value)
        assertNotEquals("done, the screen closes", Destination.ArtworkServer, controller.navigator.current.destination)
    }
}
