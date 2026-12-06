package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.SpotlightOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Selene's Move on Spotlight's row: Y on a card, Game options' Move for a game; A drops, B puts it back. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SpotlightMoveTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    private val captures = HomeKeys.card(SpotlightCard.CAPTURES.key)
    private val activity = HomeKeys.card(SpotlightCard.ACTIVITY.key)
    private val surprise = HomeKeys.card(SpotlightCard.SURPRISE.key)

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = (1..8).map { fakeGame(it) }, scope = scope)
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

    /** Where [tag] sits along the row (its layout place; drawn shifts and the move's drop don't change the order). */
    private fun x(tag: String): Float = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().first()
        .layoutInfo.coordinates.positionInRoot().x

    private fun toSurpriseCard() {
        repeat(4) { if (focused() != surprise) press(KeyEvent.KEYCODE_DPAD_LEFT) }
        assertEquals(surprise, focused())
    }

    /** The cards in the row's order, walked with Left from where the focus is (an item off screen has no place to measure). */
    private fun cardsByLeft(): List<String> {
        val seen = ArrayList<String>()
        focused()?.takeIf { it.startsWith("card:") }?.let { seen += it }
        repeat(8) {
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            val key = focused() ?: return@repeat
            if (key.startsWith("card:") && key !in seen) seen += key
        }
        return seen.reversed()
    }

    private fun hasText(text: String) = compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun yMovesACardAndADropKeepsTheOrder() {
        toSurpriseCard()
        assertTrue("a card's hints offer Move", hasText("Move"))
        press(KeyEvent.KEYCODE_BUTTON_Y)
        assertTrue("moving: A drops", hasText("Drop"))
        assertTrue("moving: B cancels", hasText("Cancel"))
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("the moved card keeps the focus", surprise, focused())
        assertTrue("Surprise me now before Activity", x(surprise) < x(activity))
        assertEquals("nothing saved before the drop", emptyList<String>(), shell.preferences.cardOrder.value)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("A dropped it, it didn't open the card", Destination.Home, controller.navigator.current.destination)
        assertEquals(listOf("captures", "surprise", "activity"), shell.preferences.cardOrder.value)
        assertTrue(x(captures) < x(surprise) && x(surprise) < x(activity))
        // after the drop the row is a row again: Right from Surprise me goes to Activity
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(activity, focused())
    }

    @Test
    fun bPutsTheCardBackAndSavesNothing() {
        toSurpriseCard()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(x(surprise) < x(captures))
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(emptyList<String>(), shell.preferences.cardOrder.value)
        assertEquals(surprise, focused())
        assertTrue("back after Activity", x(activity) < x(surprise))
        assertEquals("B only left the move", Destination.Home, controller.navigator.current.destination)
        assertEquals("back as it was", listOf(captures, activity, surprise), cardsByLeft())
    }

    @Test
    fun whileMovingTheFiltersAndTheMenuDoNothing() {
        toSurpriseCard()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        press(KeyEvent.KEYCODE_BUTTON_R2)
        press(KeyEvent.KEYCODE_BUTTON_R1)
        press(KeyEvent.KEYCODE_DPAD_UP)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("still the moving card, in the same row", surprise, focused())
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_BUTTON_Y)
        assertEquals("Y drops too", listOf("captures", "surprise", "activity"), shell.preferences.cardOrder.value)
    }

    @Test
    fun aSavedCardOrderShowsWhenSpotlightOpens() {
        compose.runOnUiThread { shell.preferences.setCardOrder(listOf("surprise", "captures", "activity")) }
        compose.waitForIdle()
        assertEquals(listOf(surprise, captures, activity), cardsByLeft())
    }

    @Test
    fun gameOptionsMoveCarriesAGameAndPinsIt() {
        compose.runOnUiThread { controller.moveGameOnHome("g3") }
        compose.waitForIdle()
        assertNull("the request is taken", controller.gameToMove)
        assertEquals(HomeKeys.tile("g3"), focused())
        assertTrue("moving", hasText("Drop"))
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf("g3", "g1", "g2"), shell.preferences.pins.value)
        assertTrue(x(HomeKeys.tile("g3")) < x(HomeKeys.tile("g1")) && x(HomeKeys.tile("g1")) < x(HomeKeys.tile("g2")))
        assertEquals("A dropped it, it didn't start the game", HomeKeys.tile("g3"), focused())
        assertEquals(Destination.Home, controller.navigator.current.destination)
    }

    @Test
    fun gameMoveGoesBackToAllGamesFirst() {
        press(KeyEvent.KEYCODE_BUTTON_R2)
        compose.runOnUiThread { controller.moveGameOnHome("g5") }
        compose.waitForIdle()
        assertEquals(HomeKeys.tile("g5"), focused())
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals("B saves nothing", emptyList<String>(), shell.preferences.pins.value)
        assertTrue(x(HomeKeys.tile("g5")) < x(HomeKeys.tile("g6")))
    }

    @Test
    fun noGameMoveInAChosenOrder() {
        compose.runOnUiThread { shell.preferences.setSpotlightOrder(SpotlightOrder.NAME) }
        compose.waitForIdle()
        assertEquals(false, controller.canMoveGamesOnHome())
        compose.runOnUiThread { controller.moveGameOnHome("g3") }
        compose.waitForIdle()
        assertNull(controller.gameToMove)
        assertTrue("not moving", !hasText("Drop"))
    }

    @Test
    fun yOnAGameStillOpensGameOptions() {
        press(KeyEvent.KEYCODE_BUTTON_Y)
        assertEquals(Destination.GameOptions("g1"), controller.navigator.current.destination)
    }
}
