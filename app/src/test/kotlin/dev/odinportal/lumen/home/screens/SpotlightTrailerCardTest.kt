package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.core.metadata.Trailer
import dev.odinportal.lumen.home.fakes.FakeMetadataRepository
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.FakeTrailerPlayers
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.media.TrailerPolicy
import dev.odinportal.lumen.home.media.TrailerState
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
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
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SpotlightTrailerCardTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val testName = TestName()

    private lateinit var scope: CoroutineScope
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        // (the Left-close test moves onto a game without a trailer, as on the device, where the next trailer waits 2.5 s)
        val withTrailers = if (testName.methodName.startsWith("aCardClosingAfterALeftMove")) 2..4 else 1..4
        val trailers = withTrailers.associate { i ->
            "g$i" to GameMetadata(gameId = "g$i", trailers = listOf(Trailer("Trailer", null, "https://example.test/g$i.mpd", null, null)))
        }
        val shell = FakeShell(
            // (g2 and g3 have been played: L2's Recently played row starts on g2, in the tile g1 had in All)
            games = (1..4).map { fakeGame(it).let { g -> if (it == 2 || it == 3) g.copy(lastPlayedAtMillis = 5_000L - it) else g } },
            scope = scope,
            metadata = FakeMetadataRepository(trailers),
            trailerPolicy = TrailerPolicy(delayMillis = 0L),
            trailerPlayers = FakeTrailerPlayers(autoFirstFrame = true),
        )
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        // the row g1..g4 (by name: Last played would put the played g2 and g3 first)
        shell.preferences.setSpotlightOrder(dev.odinportal.lumen.home.shell.SpotlightOrder.NAME)
        // (trailers autoplay only with full motion)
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
        compose.waitForIdle()
    }

    private fun playingGame(): String? = (controller.trailers.state as? TrailerState.Playing)?.request?.gameId

    /** Selene: Up / Down leave the trailer card playing; only a sideways move in the row shrinks it. */
    @Test
    fun theTrailerCardStopsOnTheButtonsAndClosesOnASidewaysMove() {
        // Spotlight opens on the first game
        compose.onNodeWithTag("tile:g1").assertIsFocused()
        assertEquals("g1", playingGame())

        // the buttons below close it (user, 2026-12-05): the trailer plays only while its tile has focus
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag(HomeKeys.PILL_PLAY).assertIsFocused()
        assertNull(playingGame())

        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag("tile:g1").assertIsFocused()
        assertEquals("g1", playingGame())

        compose.mainClock.autoAdvance = false
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(16)
        compose.onNodeWithTag("tile:g2").assertIsFocused()
        // (the next game's trailer starts at once with no delay; the first one's has stopped)
        assertNull(playingGame()?.takeIf { it == "g1" })
        compose.mainClock.autoAdvance = true
    }

    /**
     * Regression (user, 2026-12-05, Honkai: Star Rail's card closing after Left): the card shrank where its tile's slot
     * is while the tile itself was pushed aside for the newly focused tile before it, so the card overlapped that tile
     * and the row's tile then jumped right as the card went. The card must sit on its tile in every frame.
     */
    @Test
    fun aCardClosingAfterALeftMoveStaysOnItsTileInEveryFrame() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT) // g1 (no trailer) -> g2
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag(trailerCardTag("g2")).assertExists()

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            router.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT)
            router.onKeyUp(KeyEvent.KEYCODE_DPAD_LEFT)
        }
        var closingFrames = 0
        var lastTileLeft = 0f
        repeat(40) { frame ->
            compose.mainClock.advanceTimeByFrame()
            val tileLeft = compose.onNodeWithTag("tile:g2").fetchSemanticsNode().boundsInRoot.left
            lastTileLeft = tileLeft
            val card = compose.onAllNodesWithTag(trailerCardTag("g2")).fetchSemanticsNodes().singleOrNull() ?: return@repeat
            closingFrames++
            assertEquals("the closing card's left edge on its tile at frame $frame", tileLeft, card.boundsInRoot.left, 1f)
            // a game without art shows the same fallback face as its tile, never an empty glass card
            assertTrue(
                "the tile's face in the closing card at frame $frame",
                compose.onAllNodes(hasText("Game 2") and hasAnyAncestor(hasTestTag(trailerCardTag("g2")))).fetchSemanticsNodes().isNotEmpty(),
            )
        }
        assertTrue("the card shrank over several frames ($closingFrames)", closingFrames >= 5)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithTag("tile:g1").assertIsFocused()
        assertEquals("the tile came to rest where the card ended", lastTileLeft, compose.onNodeWithTag("tile:g2").fetchSemanticsNode().boundsInRoot.left, 1f)
    }

    /** A filter change replaces the row: the card closing on the old row's tile never shows on the new row's tile there. */
    @Test
    fun aFilterChangeDropsTheClosingCardInsteadOfDrawingItOnTheNewRow() {
        // Spotlight opens on the first game
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag(trailerCardTag("g1")).assertExists()

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            router.onKeyDown(KeyEvent.KEYCODE_BUTTON_L2) // All games -> Recently played
            router.onKeyUp(KeyEvent.KEYCODE_BUTTON_L2)
        }
        var newRowFrames = 0
        repeat(20) { frame ->
            compose.mainClock.advanceTimeByFrame()
            // (from the first frame the new row is composed in: g1 isn't in Recently played)
            if (compose.onAllNodesWithTag("tile:g1").fetchSemanticsNodes().isNotEmpty()) return@repeat
            newRowFrames++
            val cards = compose.onAllNodesWithTag(trailerCardTag("g1")).fetchSemanticsNodes().size
            assertEquals("g1's card on the new row at frame $frame", 0, cards)
        }
        assertTrue("the new row showed", newRowFrames > 10)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithTag("tile:g2").assertIsFocused()
    }
}
