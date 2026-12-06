package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The focused game's name beside Spotlight's tile (Selene's `PlaceTitle`): placed where the tile will come to rest, with
 * a running slide's remaining offset taken out, so it never shows anywhere else and never slides into place.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SpotlightTitleMotionTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val shell = FakeShell(games = (1..20).map { fakeGame(it) }, scope = scope)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        shell.settings.state.value = shell.settings.state.value.copy(reducedMotion = false)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { shell.preferences.swapConfirmBack.value })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = false) }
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
    }

    private fun titleLeft(): Float = compose.onNodeWithTag(SPOTLIGHT_TITLE_TAG).fetchSemanticsNode().boundsInRoot.left
    private fun tileLeft(tag: String): Float = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.left

    private fun walkTo(tag: String, presses: Int) {
        repeat(presses) {
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.mainClock.advanceTimeBy(1_000)
        }
        compose.waitForIdle()
        compose.onNodeWithTag(tag).assertIsFocused()
    }

    /** Records the title's x on every 8 ms frame for 600 ms after [keyCode], then checks it never moved. */
    private fun assertTitleStaysAtRestAfter(keyCode: Int, focusedTag: String?) {
        compose.mainClock.autoAdvance = false
        press(keyCode)
        val xs = mutableListOf<Float>()
        repeat(75) {
            compose.mainClock.advanceTimeBy(8)
            xs += titleLeft()
        }
        focusedTag?.let { compose.onNodeWithTag(it).assertIsFocused() }
        val rest = xs.last()
        assertTrue("the title is placed at its resting x from the first frame and never slides: $xs", xs.all { kotlin.math.abs(it - rest) < 0.5f })
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals("it rests beside its tile", rest, titleLeft(), 0.5f)
    }

    @Test
    fun rightPlacesTheTitleAtItsRestingPositionWhileTheRowStillGlides() {
        walkTo("tile:g6", 5)
        val restBefore = titleLeft()
        val tileBefore = tileLeft("tile:g6")
        assertTitleStaysAtRestAfter(KeyEvent.KEYCODE_DPAD_RIGHT, "tile:g7")
        // the row scrolled one tile under the anchor slot: the new title sits where the last one did
        assertEquals(restBefore, titleLeft(), 0.5f)
        assertEquals(tileBefore, tileLeft("tile:g7"), 1f)
    }

    @Test
    fun leftPlacesTheTitleAtItsRestingPositionWhileTheRowStillGlides() {
        walkTo("tile:g8", 7)
        assertTitleStaysAtRestAfter(KeyEvent.KEYCODE_DPAD_LEFT, "tile:g7")
    }

    @Test
    fun aMoveAtTheStartOfTheRowWalksTheTitleWithoutSliding() {
        // the first cards: before the anchor slot the row doesn't scroll, the focus walks and the title moves one tile on
        repeat(10) {
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            compose.mainClock.advanceTimeBy(1_000)
        }
        compose.waitForIdle()
        val first = titleLeft()
        assertTitleStaysAtRestAfter(KeyEvent.KEYCODE_DPAD_RIGHT, null)
        assertTrue("one tile further on: $first -> ${titleLeft()}", titleLeft() > first)
    }

    @Test
    fun aHeldDirectionNeverDrawsTheTitleAwayFromTheFocusedTilesRestingPlace() {
        walkTo("tile:g6", 5)
        compose.mainClock.autoAdvance = false
        // presses 100 ms apart chain into one glide that never settles between them
        repeat(4) {
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            val xs = mutableListOf<Float>()
            repeat(12) {
                compose.mainClock.advanceTimeBy(8)
                xs += titleLeft()
            }
            assertTrue("constant while the row chains: $xs", xs.all { kotlin.math.abs(it - xs.first()) < 0.5f })
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithTag("tile:g10").assertIsFocused()
    }

    /** Bright text pixels where the title is drawn. */
    private fun titleInk(): Int {
        val pixels = compose.onNodeWithTag(SPOTLIGHT_TITLE_TAG).captureToImage().toPixelMap()
        var ink = 0
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val c = pixels[x, y]
            if (c.red > 0.3f && c.green > 0.3f && c.blue > 0.3f) ink++
        }
        return ink
    }

    /** The old name never shows at the new tile's place: the title is gone in the very frame the focus moves. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theTitleIsHiddenFromTheFrameTheFocusMovesUntilItsDelay() {
        // at the start of the row, where nothing slides through the title's place while the focus moves
        repeat(10) {
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            compose.mainClock.advanceTimeBy(1_000)
        }
        compose.waitForIdle()
        assertTrue("the resting title is drawn", titleInk() > 20)
        compose.mainClock.autoAdvance = false
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        val inks = mutableListOf<Int>()
        // (frames of 16 ms: 14 of them stay inside the delay)
        repeat(14) {
            compose.mainClock.advanceTimeByFrame()
            inks += titleInk()
        }
        assertTrue("hidden for its 230 ms delay: $inks", inks.all { it == 0 })
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue("then drawn at rest", titleInk() > 20)
    }

    /**
     * The reported bug: after a held direction (or quick presses) the row still glides when the title's 230 ms delay ends,
     * and a title that followed the tile faded in off its place and slid back. Whenever it is drawn it is at rest.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun afterAHeldDirectionTheTitleIsOnlyEverDrawnAtItsRestingPlace() {
        walkTo("tile:g6", 5)
        compose.mainClock.autoAdvance = false
        // a held direction at full speed: InputRouter repeats it every 50 ms
        repeat(8) {
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.mainClock.advanceTimeBy(50)
        }
        val frames = mutableListOf<Pair<Float, Int>>()
        repeat(40) {
            compose.mainClock.advanceTimeBy(16)
            frames += titleLeft() to titleInk()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val rest = titleLeft()
        assertTrue("drawn by the end: $frames", frames.last().second > 0)
        assertTrue("never drawn away from its resting x $rest: $frames", frames.filter { it.second > 0 }.all { kotlin.math.abs(it.first - rest) < 0.5f })
    }
}
