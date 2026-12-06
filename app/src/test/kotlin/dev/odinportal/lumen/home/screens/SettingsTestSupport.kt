package dev.odinportal.lumen.home.screens

import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey

/** Shows the Settings group that holds [key] (a tap on the group) and scrolls its rows to [key] if it is off screen. */
fun ComposeContentTestRule.showSettingsRow(key: String) {
    onNodeWithTag(settingsGroupOf(key).key).performClick()
    waitForIdle()
    if (onAllNodesWithTag(key).fetchSemanticsNodes().isNotEmpty()) return
    onNode(hasScrollToKeyAction()).performScrollToKey(key)
    waitForIdle()
}
