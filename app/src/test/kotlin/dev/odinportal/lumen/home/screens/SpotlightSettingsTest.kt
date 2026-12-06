package dev.odinportal.lumen.home.screens

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import dev.odinportal.lumen.core.library.GameArtwork
import dev.odinportal.lumen.core.metadata.MetadataHttp
import dev.odinportal.lumen.core.settings.SpotlightSettings
import dev.odinportal.lumen.core.store.StoreCatalog
import dev.odinportal.lumen.core.store.StoreOwned
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.input.InputRouter
import dev.odinportal.lumen.home.shell.HomeMode
import dev.odinportal.lumen.home.shell.LumenShell
import dev.odinportal.lumen.home.shell.ShellController
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings > Spotlight as Spotlight honours it: the card switches and Pictures under cards; the row opens on the first game. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class SpotlightSettingsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var shell: FakeShell
    private lateinit var controller: ShellController
    private lateinit var router: InputRouter

    private fun start(spotlight: SpotlightSettings = SpotlightSettings(), store: ((CoroutineScope) -> StoreCatalog)? = null) {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val games = (1..12).map { fakeGame(it).copy(artwork = GameArtwork(coverUri = "file:///missing/g$it.png")) }
        shell = FakeShell(games = games, scope = scope, store = store?.invoke(scope))
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        shell.settings.state.value = shell.settings.state.value.copy(spotlight = spotlight)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        router = InputRouter(scope, swapConfirmBack = { false })
        router.sink = controller
        compose.setContent { LumenShell(controller, systemReducedMotion = true) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() {
        if (::router.isInitialized) router.reset()
        if (::scope.isInitialized) scope.cancel()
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

    @Test
    fun aCardTurnedOffLeavesTheRowAtOnce() {
        start()
        compose.onNodeWithTag(HomeKeys.card(SpotlightCard.CAPTURES.key)).assertExists()

        compose.runOnUiThread {
            shell.settings.state.value = shell.settings.state.value.let { it.copy(spotlight = it.spotlight.copy(capturesCard = false)) }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(HomeKeys.card(SpotlightCard.CAPTURES.key)).assertDoesNotExist()
        compose.onNodeWithTag(HomeKeys.card(SpotlightCard.ACTIVITY.key)).assertExists()

        // Left along the cards skips it: Activity is the first card now
        repeat(8) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        assertEquals(HomeKeys.card(SpotlightCard.ACTIVITY.key), focused())
    }

    @Test
    fun backFromSettingsWithTheFocusedCardTurnedOffTheFocusLandsInTheRow() {
        start()
        repeat(8) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        assertEquals(HomeKeys.card(SpotlightCard.CAPTURES.key), focused())
        compose.runOnUiThread { controller.navigate(dev.odinportal.lumen.home.shell.Destination.Settings) }
        compose.waitForIdle()
        compose.runOnUiThread {
            shell.settings.state.value = shell.settings.state.value.let { it.copy(spotlight = it.spotlight.copy(capturesCard = false)) }
        }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(dev.odinportal.lumen.home.shell.Destination.Home, controller.navigator.current.destination)
        val now = focused()
        assertTrue("focus is on the row, not lost: $now", now != null && (now.startsWith("card:") || now.startsWith("tile:")))
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(focused() != null)
    }

    @Test
    fun withEveryCardOffTheRowHoldsOnlyGamesAndOpensOnTheFirst() {
        start(
            SpotlightSettings(
                capturesCard = false, activityCard = false, surpriseCard = false, newsCard = false,
                storeCard = false,
            ),
        )
        SpotlightCard.entries.forEach { compose.onNodeWithTag(HomeKeys.card(it.key)).assertDoesNotExist() }
        assertEquals(HomeKeys.tile("g1"), focused())
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(HomeKeys.tile("g1"), focused())
    }

    @Test
    fun thereIsNoCollectionOrAchievementsCard() {
        // Select switches to the Collection view; the profile menu opens the Achievements hub: the row has no card for
        // either (user, 2026-12-05)
        assertEquals(
            listOf(SpotlightCard.CAPTURES, SpotlightCard.ACTIVITY, SpotlightCard.SURPRISE, SpotlightCard.NEWS, SpotlightCard.STORE),
            SpotlightCard.entries,
        )
        start()
        compose.onNodeWithTag(HomeKeys.card("library")).assertDoesNotExist()
        compose.onNodeWithTag(HomeKeys.card("achievements")).assertDoesNotExist()
        assertTrue(SpotlightSettingsKeys.CARDS.none { it.endsWith("library") || it.endsWith("achievements") })
    }

    @Test
    fun spotlightOpensOnTheFirstGameWithTheCardsToItsLeft() {
        start()
        assertEquals(HomeKeys.tile("g1"), focused())
        // the cards are still there, to the left: the last one shown (no store on this device: Surprise me)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(HomeKeys.card(SpotlightCard.SURPRISE.key), focused())
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(HomeKeys.tile("g1"), focused())
    }

    @Test
    fun leftOfTheFirstGameIsTheStoreCardWhenItIsShown() {
        start(store = ::offlineStore)
        compose.onNodeWithTag(HomeKeys.card(SpotlightCard.STORE.key)).assertExists()
        assertEquals(HomeKeys.tile("g1"), focused())
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(HomeKeys.card(SpotlightCard.STORE.key), focused())
    }

    private fun offlineStore(scope: CoroutineScope): StoreCatalog {
        val folder = File(ApplicationProvider.getApplicationContext<Application>().cacheDir, "store").apply { deleteRecursively(); mkdirs() }
        val offline = object : MetadataHttp {
            override suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray = throw IOException("offline")
            override suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): ByteArray =
                throw IOException("offline")
        }
        return StoreCatalog(scope, offline, folder, owned = { StoreOwned.NONE }, deviceCountry = { "US" }, io = Dispatchers.Main.immediate)
    }

    @Test
    fun withoutPicturesUnderCardsDownStaysOnTheCard() {
        start(SpotlightSettings(cardPictures = false))
        repeat(8) { if (focused() != HomeKeys.card(SpotlightCard.SURPRISE.key)) press(KeyEvent.KEYCODE_DPAD_LEFT) }
        assertEquals(HomeKeys.card(SpotlightCard.SURPRISE.key), focused())
        compose.onNodeWithTag(HomeKeys.pic(SpotlightCard.SURPRISE, 0)).assertDoesNotExist()

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(HomeKeys.card(SpotlightCard.SURPRISE.key), focused())
    }

    @Test
    fun theBackgroundShadeScalesEveryShade() {
        val full = spotlightShades(0.6f, 1f)
        assertEquals(0.6f, full.left, 1e-6f)
        assertEquals(0.7f, full.bottom, 1e-6f)
        assertEquals(0.5f, full.top, 1e-6f)
        val quarter = spotlightShades(0.6f, 0.25f)
        assertEquals(0.15f, quarter.left, 1e-6f)
        assertEquals(0.175f, quarter.bottom, 1e-6f)
        assertEquals(0.125f, quarter.top, 1e-6f)
        val off = spotlightShades(0.88f, 0f)
        assertEquals(SpotlightShades(0f, 0f, 0f), off)
    }
}
