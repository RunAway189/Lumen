package dev.odinportal.lumen.home.screenshots

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import dev.odinportal.lumen.home.screens.SettingsGroup
import java.io.File
import org.junit.Assert.assertTrue
import org.robolectric.annotation.Config

/**
 * The main screens at the window sizes the README lists (720p, 1080p, 4:3, 20:9, 16:10 and 720p at 130 % font size),
 * written to `app/build/outputs/screens/<size>/<screen>.png` with a [LayoutAudit] report beside each.
 *
 * Always on: the [regression] screens at every size, asserted like [FormFactorLayoutTest] (nothing off screen, flush
 * against an edge, cut, squeezed or overflowing its box; one-layer screens without overlaps; the key words whole). The whole [sweep]
 * renders when asked: `LUMEN_SCREENS=all` (or a comma list of [Panel.label]s), for example
 * `LUMEN_SCREENS=all ./gradlew :app:testDebugUnitTest --tests '*ScreenSweep*' --rerun`; its audits are written, and
 * asserted only for the [regression] screens.
 */
abstract class ScreenSweep : FormFactorLayoutTest() {
    override val outDir: File get() = File("build/outputs/screens/${panel.label}")

    private val all: Boolean
        get() {
            val asked = System.getenv("LUMEN_SCREENS")?.split(',')?.map { it.trim() }.orEmpty()
            return "all" in asked || panel.label in asked
        }

    /** The screens checked on every run at this size. */
    protected open val regression: Set<String> = REGRESSION

    override val checked: Set<String> get() = if (all) SWEEP + regression else regression

    override val asserted: Boolean get() = testName.methodName in regression

    // letters cut at the foot of their box (a larger font size in a box of fixed height) count too
    override val alsoChecked = setOf(LayoutAudit.Kind.OVERFLOW)

    override fun audit(name: String, report: LayoutAudit.Report) {
        super.audit(name, report)
        if (asserted && name == "settings") assertGroupsClearOfHints()
    }

    /**
     * The settings groups' column scrolls above the hint bar, never under it (at 130 % font size on a 720p panel its
     * last groups ran under "Back"). [LayoutAudit] lets a scrolling list pass under the bar (the rows do, behind their
     * fade), so the groups are checked here: whatever is drawn of each group's name stays above the bar's hints.
     */
    private fun assertGroupsClearOfHints() {
        val hint = SemanticsMatcher("a hint") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("hint:") == true }
        val hintTop = compose.onAllNodes(hint, useUnmergedTree = true).fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        for (group in SettingsGroup.entries) {
            for (node in compose.onAllNodes(hasText(group.label), useUnmergedTree = true).fetchSemanticsNodes()) {
                val shown = node.boundsInRoot
                if (shown.height <= 0f) continue
                assertTrue("${panel.label} settings: \"${group.label}\" drawn down to ${shown.bottom}, under the hints at $hintTop", shown.bottom <= hintTop + 1f)
            }
        }
    }

    companion object {
        /** Every screen of the sweep, by [ScreenshotTest] method. */
        val SWEEP = setOf(
            "spotlight", "home", "details", "store", "settings", "settingsSoundSection", "settingsLibrarySection", "setupCheck",
            "onboarding", "profileMenu", "achievements", "achievementsHub", "activity", "search", "gameOptions",
            "dialogRemoveLongTitle", "quickPanel", "quickPanelEnd", "pinPad", "whoIsPlaying", "startMenu", "systemStatus",
        )

        /** The screens asserted at every size on every run (about 5 s a render). */
        val REGRESSION = setOf("home", "homeCompat", "spotlightCompat", "settings", "gameOptions", "pinPad", "quickPanel", "quickPanelEnd")
    }
}

@Config(application = Application::class, qualifiers = "w648dp-h368dp-land-320dpi")
class ScreenSweep720pTest : ScreenSweep() {
    override val panel = Panel.SWEEP_720P
}

@Config(application = Application::class, qualifiers = "w776dp-h440dp-land-400dpi")
class ScreenSweep1080pTest : ScreenSweep() {
    override val panel = Panel.SWEEP_1080P
}

@Config(application = Application::class, qualifiers = "w648dp-h488dp-land-320dpi")
class ScreenSweepFourThreeTest : ScreenSweep() {
    override val panel = Panel.SWEEP_4_3
}

@Config(application = Application::class, qualifiers = "w968dp-h440dp-land-400dpi")
class ScreenSweepTwentyNineTest : ScreenSweep() {
    override val panel = Panel.SWEEP_20_9
}

@Config(application = Application::class, qualifiers = "w968dp-h608dp-land-320dpi")
class ScreenSweepSixteenTenTest : ScreenSweep() {
    override val panel = Panel.SWEEP_16_10
}

@Config(application = Application::class, qualifiers = "w648dp-h368dp-land-320dpi", fontScale = 1.3f)
class ScreenSweep720pLargeFontTest : ScreenSweep() {
    override val panel = Panel.SWEEP_720P_FONT

    // at 130 % Game options' last rows start below the fold of its list (they scroll into view with the focus)
    override fun keyWords(name: String): List<String> = super.keyWords(name) - if (name == "game-options") setOf("Rename", "Hidden") else emptySet()
}
