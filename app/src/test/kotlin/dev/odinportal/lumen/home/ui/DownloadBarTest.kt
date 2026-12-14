package dev.odinportal.lumen.home.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.theme.LumenTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w832dp-h468dp-land-xhdpi")
class DownloadBarTest {
    @get:Rule
    val compose = createComposeRule()

    /** User, 2026-12-14: the bar went as soon as the trailer opened over the game's tile. */
    @Test
    fun theBarStaysWhileTheTrailerPlaysOverTheTile() {
        compose.setContent {
            LumenTheme(UiSettings(reducedMotion = true), reducedMotion = true) {
                CompositionLocalProvider(LocalDownloadProgress provides { id -> if (id == "g1") 0.4f else null }) {
                    Box {
                        TrailerCard(GameView(fakeGame(1), null), { 1f }, { 1f }, Modifier.testTag("downloading"), video = { Box(it) })
                        TrailerCard(GameView(fakeGame(2), null), { 1f }, { 1f }, Modifier.testTag("other"), video = { Box(it) })
                    }
                }
            }
        }
        compose.onNode(hasTestTag(downloadBarTag("g1")) and hasAnyAncestor(hasTestTag("downloading"))).assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithTag(downloadBarTag("g2")).fetchSemanticsNodes().size)
    }
}
