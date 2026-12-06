package dev.odinportal.lumen.home.shell

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.screens.HomeKeys
import dev.odinportal.lumen.home.screens.SettingsGroup
import dev.odinportal.lumen.home.screens.SpotlightCard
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

/** Selene's screen switch (`LoginScene.Show`): the new screen slides in from its side while the old one slides out the other way. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class ScreenTransitionTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var scope: CoroutineScope
    private lateinit var controller: ShellController

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val shell = FakeShell(games = (1..6).map { fakeGame(it) }, scope = scope)
        shell.preferences.setHomeMode(HomeMode.SPOTLIGHT)
        shell.settings.state.value = shell.settings.state.value.copy(reducedMotion = false)
        controller = ShellController(shell.deps, startWithOnboarding = false)
        compose.setContent { LumenShell(controller, systemReducedMotion = false) }
        compose.waitForIdle()
    }

    @After
    fun tearDown() = scope.cancel()

    private fun left(tag: String): Float? =
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.left

    @Test
    fun theOldScreenSlidesOutTheOtherWayWhileTheNewOneSlidesIn() {
        val card = HomeKeys.card(SpotlightCard.SURPRISE.key)
        val homeRest = left(card)!!
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { controller.navigate(Destination.Settings) }
        repeat(10) { compose.mainClock.advanceTimeBy(16); left(card) }
        val homeLeaving = left(card)
        val settingsArriving = left(SettingsGroup.START_UP.key)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val settingsRest = left(SettingsGroup.START_UP.key)!!
        assertTrue("Home is still drawn while it leaves", homeLeaving != null)
        assertTrue("Home slides left as Settings opens: $homeRest -> $homeLeaving", homeLeaving!! < homeRest - 10f)
        assertTrue("Settings comes in from the right: $settingsArriving -> $settingsRest", settingsArriving!! > settingsRest + 10f)

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { controller.back() }
        repeat(10) { compose.mainClock.advanceTimeBy(16); left(card) }
        val settingsLeaving = left(SettingsGroup.START_UP.key)
        val homeArriving = left(card)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue("Settings slides right as it closes: $settingsRest -> $settingsLeaving", settingsLeaving!! > settingsRest + 10f)
        assertTrue("Home comes back from the left: $homeArriving -> $homeRest", homeArriving!! < homeRest - 10f)
        assertEquals(homeRest, left(card)!!, 1f)
        compose.onNodeWithTag(card).assertExists()
    }
}
