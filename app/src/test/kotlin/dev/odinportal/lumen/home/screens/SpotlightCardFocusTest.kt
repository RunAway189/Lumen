package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import dev.odinportal.lumen.core.library.GameArtwork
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Spotlight's section cards and the pictures under them (Selene's CardShowcase). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SpotlightCardFocusTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val games = (1..12).map { fakeGame(it).copy(artwork = GameArtwork(coverUri = "file:///missing/g$it.png")) }
        shell = FakeShell(games = games, scope = scope)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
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

    private fun focused(): String? = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        .firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    private fun toSurpriseCard() {
        repeat(8) { if (focused() != HomeKeys.card(SpotlightCard.SURPRISE.key)) press(KeyEvent.KEYCODE_DPAD_LEFT) }
        assertEquals(HomeKeys.card(SpotlightCard.SURPRISE.key), focused())
    }

    @Test
    fun backFromAPictureComesBackToThatPicture() {
        toSurpriseCard()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(HomeKeys.pic(SpotlightCard.SURPRISE, 1), focused())
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(Destination.Surprise, controller.navigator.current.destination)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(Destination.Home, controller.navigator.current.destination)
        assertEquals(HomeKeys.pic(SpotlightCard.SURPRISE, 1), focused())
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(HomeKeys.card(SpotlightCard.SURPRISE.key), focused())
    }

    /** Surprise's pictures are drawn at random once per visit to the card: the library updating must not draw them again under the focus. */
    @Test
    fun surprisePicturesStayPutWhileTheLibraryUpdates() {
        toSurpriseCard()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        val shown = surpriseTitles()
        assertEquals(true, shown.size >= 2)
        repeat(4) { round ->
            compose.runOnUiThread {
                shell.library.replaceAll(shell.library.all().map { if (it.id == "g1") it.copy(totalPlayMillis = 1_000L * (round + 1)) else it })
            }
            compose.waitForIdle()
            assertEquals("the same pictures after update ${round + 1}", shown, surpriseTitles())
        }
        assertEquals(HomeKeys.pic(SpotlightCard.SURPRISE, 1), focused())
    }

    private fun texts(node: androidx.compose.ui.semantics.SemanticsNode): List<String> =
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.children.flatMap(::texts)

    private fun surpriseTitles(): List<String> = (0 until 8).mapNotNull { index ->
        compose.onAllNodes(androidx.compose.ui.test.hasTestTag(HomeKeys.pic(SpotlightCard.SURPRISE, index)), useUnmergedTree = true)
            .fetchSemanticsNodes().firstOrNull()?.let { texts(it).joinToString("|") }
    }
}
