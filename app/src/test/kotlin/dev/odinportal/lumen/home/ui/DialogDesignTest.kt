package dev.odinportal.lumen.home.ui

import android.app.Application
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import dev.odinportal.lumen.core.metadata.IngestState
import dev.odinportal.lumen.core.settings.MediaConsent
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.NoticeKind
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.shell.ShellDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The question card and the notice (user, 2026-12-05: "improve the design"): which answer is focused and what each press
 * does, and the layout rules: nothing clipped however long the title, equal answers, capped line counts, no word left
 * alone on a last line, a notice as wide as its text and clear of the download card. Real text layout (native graphics).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w840dp-h480dp-land-369dpi")
class DialogDesignTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private var answered: Boolean? = null

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = (1..3).map { fakeGame(it) }, scope = scope)
        // (already answered: the home doesn't ask on its own)
        shell.mediaStorage.state.value = MediaDownloads(consent = MediaConsent.NOT_NOW)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() = scope.cancel()

    private fun ask(title: String = "Remove Game 1?", body: String = "The game stays installed.", warning: Boolean = true, yes: String = "Remove") {
        compose.runOnUiThread {
            controller.openDialog(
                ShellDialog(
                    icon = LumenIcon.DELETE,
                    title = title,
                    body = body,
                    yesLabel = yes,
                    noLabel = "Keep it",
                    warning = warning,
                    widthSu = ShellDialog.WIDTH,
                    onYes = { answered = true },
                    onNo = { answered = false },
                ),
            )
        }
        compose.waitForIdle()
    }

    private fun press(action: InputAction) {
        compose.runOnUiThread { controller.onAction(action, isRepeat = false) }
        compose.waitForIdle()
    }

    private fun bounds(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun layout(tag: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        assertTrue(compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results))
        return results.single()
    }

    @Test
    fun theSafeAnswerIsFocusedFirstAndLeftRightMoveBetweenTheAnswers() {
        ask()
        compose.onNodeWithTag(DIALOG_NO_TAG).assertIsSelected()
        compose.onNodeWithTag(DIALOG_YES_TAG).assertIsNotSelected()
        press(InputAction.RIGHT)
        compose.onNodeWithTag(DIALOG_YES_TAG).assertIsSelected()
        compose.onNodeWithTag(DIALOG_NO_TAG).assertIsNotSelected()
        press(InputAction.RIGHT) // already on the last answer: stays
        compose.onNodeWithTag(DIALOG_YES_TAG).assertIsSelected()
        press(InputAction.LEFT)
        compose.onNodeWithTag(DIALOG_NO_TAG).assertIsSelected()
        assertNull("moving never answers", answered)
    }

    @Test
    fun aAnswersTheFocusedAnswer() {
        ask()
        press(InputAction.RIGHT)
        press(InputAction.CONFIRM)
        assertEquals(true, answered)
        assertNull(controller.dialog)
        compose.onNodeWithTag(DIALOG_TAG).assertDoesNotExist()
    }

    @Test
    fun bAnswersSafelyEvenWithYesFocused() {
        ask()
        press(InputAction.RIGHT)
        press(InputAction.BACK)
        assertEquals(false, answered)
        assertNull(controller.dialog)
    }

    @Test
    fun homeAnswersAsB() {
        ask()
        press(InputAction.RIGHT)
        compose.runOnUiThread { controller.goHome() }
        compose.waitForIdle()
        assertEquals(false, answered)
        assertNull(controller.dialog)
    }

    @Test
    fun aTapOnAnAnswerAnswersIt() {
        ask()
        compose.onNodeWithTag(DIALOG_YES_TAG).performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(true, answered)
    }

    @Test
    fun upAndDownMoveBetweenTheSwitchesAndTheAnswers() {
        compose.runOnUiThread { controller.askMediaDownloads(unasked = false) }
        compose.waitForIdle()
        compose.onNodeWithTag(DIALOG_YES_TAG).assertIsSelected() // Download is where it starts
        press(InputAction.UP)
        compose.onNodeWithTag(DIALOG_SWITCH_TAG + 1).assertIsSelected()
        compose.onNodeWithTag(DIALOG_YES_TAG).assertIsNotSelected()
        compose.onNodeWithTag(DIALOG_NO_TAG).assertIsNotSelected()
        press(InputAction.UP)
        compose.onNodeWithTag(DIALOG_SWITCH_TAG + 0).assertIsSelected()
        compose.onNodeWithTag(DIALOG_SWITCH_TAG + 1).assertIsNotSelected()
        press(InputAction.CONFIRM)
        assertFalse("A toggles the focused switch", controller.dialog!!.switches[0].checked)
        press(InputAction.LEFT) // Left/Right only move between the answers
        compose.onNodeWithTag(DIALOG_SWITCH_TAG + 0).assertIsSelected()
        press(InputAction.DOWN)
        press(InputAction.DOWN)
        compose.onNodeWithTag(DIALOG_YES_TAG).assertIsSelected()
    }

    @Test
    fun aLongTitleWrapsInsideTheCardAndNothingIsClipped() {
        ask(
            title = "Remove The Legend of Heroes: Trails through Daybreak II Deluxe Edition and every one of its downloadable extras?",
            body = "The game stays installed.",
        )
        val card = bounds(DIALOG_CARD_TAG)
        val title = bounds(DIALOG_TITLE_TAG)
        val body = bounds(DIALOG_BODY_TAG)
        val no = bounds(DIALOG_NO_TAG)
        val yes = bounds(DIALOG_YES_TAG)
        val titleLayout = layout(DIALOG_TITLE_TAG)
        assertEquals("capped at three lines", DIALOG_TITLE_MAX_LINES, titleLayout.lineCount)
        assertEquals("the node is as tall as its lines", titleLayout.size.height.toFloat(), title.height, 1f)
        listOf(title, body, no, yes).forEach { assertTrue("$it inside the card $card", card.contains(it)) }
        assertTrue("title above the line", title.bottom <= body.top)
        assertTrue("line above the answers", body.bottom <= no.top)
    }

    @Test
    fun theAnswersAreEqualAndSpanTheCard() {
        ask(yes = "Remove everything from this device")
        val card = bounds(DIALOG_CARD_TAG)
        val no = bounds(DIALOG_NO_TAG)
        val yes = bounds(DIALOG_YES_TAG)
        // (laid-out sizes: the focused answer is drawn 3 % larger)
        val noSize = compose.onNodeWithTag(DIALOG_NO_TAG).fetchSemanticsNode().size
        val yesSize = compose.onNodeWithTag(DIALOG_YES_TAG).fetchSemanticsNode().size
        assertEquals("equal height", noSize.height, yesSize.height)
        assertEquals("equal width (to a rounding pixel)", noSize.width.toFloat(), yesSize.width.toFloat(), 1f)
        assertEquals("level", no.center.y, yes.center.y, 0.5f)
        assertTrue("the safe answer on the left", no.right < yes.left)
        assertTrue("together they span most of the card", yes.right - no.left > card.width * 0.85f)
    }

    @Test
    fun aLongLineIsCappedAtFourLines() {
        ask(
            body = "Its playtime, favourites and screenshots stay in Activity and Captures, and a library update may bring the game " +
                "back later. Lumen does not touch the game's own files or saves, so nothing in the game itself is lost when it " +
                "goes, and you can add it again whenever you like from the source it came from.",
        )
        val body = layout(DIALOG_BODY_TAG)
        assertEquals(DIALOG_BODY_MAX_LINES, body.lineCount)
        assertTrue("ellipsised, not cut off", body.hasVisualOverflow || body.isLineEllipsized(DIALOG_BODY_MAX_LINES - 1))
        assertTrue(bounds(DIALOG_CARD_TAG).contains(bounds(DIALOG_BODY_TAG)))
    }

    @Test
    fun noWordIsLeftAloneOnTheLastLine() {
        val bodies = listOf(
            "It leaves your library. The game itself stays installed, with its saves and settings.",
            "Android asks once more before it restarts, and anything unsaved in a game is lost.",
            "Covers, backgrounds, logos and screenshots from Steam and IGDB, a few megabytes per game.",
        )
        bodies.forEach { text ->
            ask(body = text)
            val body = layout(DIALOG_BODY_TAG)
            if (body.lineCount >= 2) {
                val widths = (0 until body.lineCount).map { body.getLineRight(it) - body.getLineLeft(it) }
                assertTrue("\"$text\" ends on a short line: $widths", widths.last() >= widths.max() * 0.4f)
            }
            press(InputAction.BACK)
        }
    }

    @Test
    fun aNoticeHasNoAppLabelAndIsAsWideAsItsText() {
        compose.runOnUiThread { controller.showNotice("Couldn't start BALL x PIT", "It closed as soon as it opened.") }
        compose.waitForIdle()
        compose.onNodeWithText("Lumen").assertDoesNotExist()
        compose.onNodeWithText("Couldn't start BALL x PIT").assertExists()
        val short = bounds(NOTICE_TAG).width
        compose.runOnUiThread {
            controller.showNotice(
                "Saved",
                "Your settings are saved and Lumen uses them from the next time it opens.",
                NoticeKind.DONE,
            )
        }
        compose.waitForIdle()
        val notice = bounds(NOTICE_TAG)
        val body = layout(NOTICE_BODY_TAG)
        assertTrue("a long line wraps to two, never more", body.lineCount in 1..2)
        assertTrue("its width follows its text: $short then ${notice.width}", short < notice.width)
        assertEquals("a short title stays on one line", 1, layout(NOTICE_TITLE_TAG).lineCount)
    }

    /** QA 2026-12-05: a question's hints were drawn under its dim and looked greyed out; they come after it, on top. */
    @Test
    fun aQuestionsHintsAreDrawnOverItsDim() {
        ask()
        val tags = compose.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher("tagged") {
                it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { null } != null
            },
        ).fetchSemanticsNodes().map { it.config[androidx.compose.ui.semantics.SemanticsProperties.TestTag] }
        val dim = tags.indexOf(DIALOG_TAG)
        val hint = tags.indexOfFirst { it.startsWith("hint:") }
        assertTrue("the dim ($dim) and a hint ($hint) show: $tags", dim >= 0 && hint >= 0)
        assertTrue("the hints come after the dim: $tags", hint > dim)
    }

    private fun hintRects(): List<Rect> = compose.onAllNodes(
        androidx.compose.ui.test.SemanticsMatcher("a hint") {
            it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { null }?.startsWith("hint:") == true
        },
    ).fetchSemanticsNodes().map { it.boundsInRoot }

    /**
     * QA 2026-12-05: under the top bar a notice covered the row it was about, and bottom right above the hints it covered
     * a list's toggle (the Kids' profile's games). It sits in the hint bar, between its left and right hints.
     */
    @Test
    fun aNoticeSitsInTheHintBarBetweenItsHintsClearOfTheDownloadCard() {
        shell.mediaStorage.state.value = MediaDownloads(consent = MediaConsent.ALLOWED)
        shell.metadata.ingest.value = IngestState.Running(done = 1, total = 4, currentTitle = "Game 1")
        compose.runOnUiThread { controller.showNotice("Couldn't load Steam art", "Steam didn't answer.") }
        compose.waitForIdle()
        val card = bounds(DOWNLOAD_CARD_TAG)
        val notice = bounds(NOTICE_TAG)
        val hints = hintRects()
        assertTrue("the hint bar shows", hints.isNotEmpty())
        assertTrue("no overlap with the card: card $card, notice $notice", !notice.overlaps(card))
        hints.forEach { assertTrue("clear of the hint $it: $notice", !notice.overlaps(it)) }
        assertTrue("level with the hints: $notice, $hints", kotlin.math.abs(notice.center.y - hints.first().center.y) < 3f)
        assertTrue("between the hints: $notice, $hints", hints.any { it.right <= notice.left } && hints.any { it.left >= notice.right })
    }

    private fun Rect.contains(other: Rect): Boolean =
        other.left >= left - 0.5f && other.top >= top - 0.5f && other.right <= right + 0.5f && other.bottom <= bottom + 0.5f
}
