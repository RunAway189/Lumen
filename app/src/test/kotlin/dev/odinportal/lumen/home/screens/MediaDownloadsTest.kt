package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.odinportal.lumen.core.metadata.IngestState
import dev.odinportal.lumen.core.settings.MediaConsent
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.core.settings.TrailerCacheSize
import dev.odinportal.lumen.home.fakes.FakeMediaStorage
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.Destination
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import dev.odinportal.lumen.home.ui.DIALOG_TAG
import dev.odinportal.lumen.home.ui.DOWNLOAD_CARD_TAG
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class MediaDownloadsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    private fun start(downloads: MediaDownloads?) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        shell = FakeShell(games = (1..3).map { fakeGame(it) }, scope = scope, mediaStorage = FakeMediaStorage(downloads))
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

    private fun afterGuard() {
        shell.now += 1_000
    }

    private val unanswered = MediaDownloads(consent = MediaConsent.UNASKED)

    private val downloads: MediaDownloads get() = shell.mediaStorage.state.value!!

    /** A fresh install (no stored choice) downloads at once: no question on the first home, the library is fetched. */
    @Test
    fun aFreshInstallDownloadsWithoutAsking() {
        start(MediaDownloads())

        assertEquals(MediaConsent.ALLOWED, downloads.consent)
        assertNull(controller.dialog)
        compose.onNodeWithTag(DIALOG_TAG).assertDoesNotExist()
        assertEquals(listOf("g1", "g2", "g3"), shell.metadata.ingestRequests.single().toList())
    }

    /** Not now (or Stop downloads) chosen before stays: nothing is fetched and nothing asks. */
    @Test
    fun aStoredNotNowStaysOff() {
        start(MediaDownloads(consent = MediaConsent.NOT_NOW))

        assertEquals(MediaConsent.NOT_NOW, downloads.consent)
        assertNull(controller.dialog)
        assertTrue(shell.metadata.ingestRequests.isEmpty())
    }

    /** An older install that never answered is still asked once on the first home with games. */
    @Test
    fun theHomeAsksBeforeTheFirstDownloadAndNothingIsFetchedUntilDownload() {
        start(unanswered)

        compose.onNodeWithTag(DIALOG_TAG).assertExists()
        compose.onNodeWithText("Download game media?").assertExists()
        assertTrue("no ingest before consent", shell.metadata.ingestRequests.isEmpty())

        afterGuard()
        press(KeyEvent.KEYCODE_BUTTON_A)

        assertEquals(MediaConsent.ALLOWED, downloads.consent)
        assertNull(controller.dialog)
        assertEquals(listOf("g1", "g2", "g3"), shell.metadata.ingestRequests.single().toList())
    }

    @Test
    fun aPressRightAsTheQuestionOpensDoesNotAnswerIt() {
        start(unanswered)

        press(KeyEvent.KEYCODE_BUTTON_A)

        assertNotNull(controller.dialog)
        assertEquals(MediaConsent.UNASKED, downloads.consent)
    }

    @Test
    fun notNowKeepsDownloadsOffAndDoesNotAskAgain() {
        start(unanswered)

        press(KeyEvent.KEYCODE_BUTTON_B)

        assertEquals(MediaConsent.NOT_NOW, downloads.consent)
        assertNull(controller.dialog)
        compose.onNodeWithTag(DIALOG_TAG).assertDoesNotExist()
        assertTrue(shell.metadata.ingestRequests.isEmpty())
    }

    @Test
    fun theSwitchesChooseWhatIsDownloaded() {
        start(unanswered)

        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(1, controller.dialog!!.focusedRow)
        afterGuard()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertFalse(controller.dialog!!.switches[1].checked)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)

        assertEquals(MediaDownloads(consent = MediaConsent.ALLOWED, gameArt = true, trailers = false), downloads)
    }

    @Test
    fun theDownloadCardShowsWhatIsFetchedAndHowFar() {
        start(MediaDownloads(consent = MediaConsent.ALLOWED))

        compose.runOnUiThread { shell.metadata.ingest.value = IngestState.Running(done = 11, total = 40, currentTitle = "Hades") }
        compose.waitForIdle()
        compose.onNodeWithTag(DOWNLOAD_CARD_TAG).assertExists()
        compose.onNodeWithText("Game media").assertExists()
        compose.onNodeWithText("Hades · 12 of 40").assertExists()
        assertEquals(11f / 40f, controller.downloadCard!!.fraction)

        compose.runOnUiThread { shell.metadata.ingest.value = IngestState.Idle }
        compose.waitForIdle()
        val done = controller.downloadCard!!
        assertTrue(done.finished)
        assertEquals("Downloaded", done.line)
        assertEquals(1f, done.fraction)

        compose.runOnUiThread { shell.metadata.ingest.value = IngestState.Paused("A game is running") }
        compose.waitForIdle()
        assertNull(controller.downloadCard)
    }

    @Test
    fun withProgressCardsOffNoDownloadCardShows() {
        start(MediaDownloads(consent = MediaConsent.ALLOWED))
        compose.runOnUiThread {
            shell.settings.state.value = shell.settings.state.value.let { it.copy(notifications = it.notifications.copy(progressCards = false)) }
            shell.metadata.ingest.value = IngestState.Running(done = 11, total = 40, currentTitle = "Hades")
        }
        compose.waitForIdle()
        compose.onNodeWithTag(DOWNLOAD_CARD_TAG).assertDoesNotExist()
        assertNotNull("still followed for Settings' row", controller.downloadCard)

        // turned back on, the card shows at once
        compose.runOnUiThread {
            shell.settings.state.value = shell.settings.state.value.let { it.copy(notifications = it.notifications.copy(progressCards = true)) }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(DOWNLOAD_CARD_TAG).assertExists()
    }

    @Test
    fun settingsStopsDownloadsAfterSeleneQuestion() {
        start(MediaDownloads(consent = MediaConsent.ALLOWED))
        openSettingsRow(DownloadSettingsKeys.MEDIA)

        compose.onNodeWithText("Stop downloads?").assertExists()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)

        assertEquals(MediaConsent.NOT_NOW, downloads.consent)
    }

    @Test
    fun settingsAsksForConsentAgainWhenDownloadsAreOff() {
        start(MediaDownloads(consent = MediaConsent.NOT_NOW))
        openSettingsRow(DownloadSettingsKeys.MEDIA)

        compose.onNodeWithText("Download game media?").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)

        assertEquals(MediaConsent.ALLOWED, downloads.consent)
    }

    @Test
    fun settingsSwitchesArtTrailersAndTheTrailerCache() {
        start(MediaDownloads(consent = MediaConsent.ALLOWED))
        compose.runOnUiThread { controller.navigate(Destination.Settings) }
        compose.waitForIdle()

        clickRow(DownloadSettingsKeys.GAME_ART)
        clickRow(DownloadSettingsKeys.TRAILERS)
        clickRow(DownloadSettingsKeys.TRAILER_CACHE)
        // the cache's list opens on 300 MB: one down is 1 GB
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_A)

        assertFalse(downloads.gameArt)
        assertFalse(downloads.trailers)
        assertEquals(TrailerCacheSize.GB_1, downloads.trailerCache)
    }

    @Test
    fun clearingDownloadedMediaShowsItsSizeAndAsksFirst() {
        start(MediaDownloads(consent = MediaConsent.ALLOWED))
        shell.mediaStorage.bytes = 1_288_490_189L
        openSettingsRow(DownloadSettingsKeys.CLEAR)

        compose.onNodeWithText("Clear downloaded media?").assertExists()
        compose.onNodeWithText("Removes 1.2 GB of art and cached trailers.")
            .assertExists()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("the safe answer is chosen first", 0, shell.mediaStorage.cleared)

        openSettingsRow(DownloadSettingsKeys.CLEAR)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(1, shell.mediaStorage.cleared)
        assertEquals(0L, controller.mediaBytes)
    }

    private fun openSettingsRow(key: String) {
        if (controller.navigator.current.destination != Destination.Settings) {
            compose.runOnUiThread { controller.navigate(Destination.Settings) }
            compose.waitForIdle()
        }
        clickRow(key)
    }

    private fun clickRow(key: String) {
        compose.showSettingsRow(key)
        compose.onNodeWithTag(key).performClick()
        compose.waitForIdle()
    }
}
