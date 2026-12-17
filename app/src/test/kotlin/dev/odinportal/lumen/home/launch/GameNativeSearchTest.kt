package dev.odinportal.lumen.home.launch

import dev.odinportal.lumen.home.launch.GameNativeSearch.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Typing a game's title into GameNative's library search for the player, against a fake GameNative. */
class GameNativeSearchTest {
    private val labels = GameNativeLabels()

    /** GameNative's search field (an Android EditText inside its Compose search bar). */
    private class FakeField : GnNode {
        var typed: String? = null
        var entered = 0
        override val text: CharSequence? get() = typed
        override val description: CharSequence? = null
        override val isVisible = true
        override val isClickable = true
        override val isSelected = false
        override val isScrollable = false
        override val top = 0
        override val left = 0
        override val children: List<GnNode> = emptyList()
        override val isEditable = true
        override fun click() = true
        override fun scrollForward() = false
        override fun scrollBackward() = false
        override fun setText(text: String): Boolean {
            typed = text
            return true
        }
        override fun imeEnter(): Boolean {
            entered++
            return true
        }
    }

    /** The library; its Search button (an icon inside a clickable box) opens the search bar. */
    private class FakeGameNative {
        var searchPresses = 0
        var otherPresses = 0
        val field = FakeField()
        var onPage = false

        fun window(): FakeGnNode {
            if (onPage) return GameNativeTrees.page("Hades", installed = false)
            val searchBar = if (searchPresses > 0) listOf<GnNode>(field) else emptyList()
            return FakeGnNode(
                children = listOf(
                    FakeGnNode(description = "Options", isClickable = true, onClick = { otherPresses++; true }),
                    FakeGnNode(
                        isClickable = true,
                        onClick = { searchPresses++; true },
                        children = listOf(FakeGnNode(description = "Search")),
                    ),
                    GameNativeTrees.card("Brotato", installed = true),
                ) + searchBar,
            )
        }
    }

    private fun full(node: GnNode) = GameNativeScan.Window(GameNativeScreens.flatten(node), fullScreen = true)
    private fun dialog(node: GnNode) = GameNativeScan.Window(GameNativeScreens.flatten(node), fullScreen = false)

    private fun run(search: GameNativeSearch, windows: () -> List<GameNativeScan.Window>, front: () -> Boolean = { true }, onBack: () -> Unit = {}): Step {
        var at = 0L
        repeat(200) {
            at += GameNativeSearch.LOOK_EVERY_MS
            when (val step = search.step(GameNativeScan.Look(front(), windows(), at))) {
                Step.Back -> onBack()
                is Step.Done -> return step
                Step.Wait -> Unit
            }
        }
        error("the search never finished")
    }

    @Test
    fun itPressesSearchOnceAndTypesTheTitleWithoutItsMarks() {
        val gn = FakeGameNative()
        val step = run(GameNativeSearch("Hades™ II", labels, 0), { listOf(full(gn.window())) })

        assertEquals(Step.Done(true, "typed"), step)
        assertEquals("Hades II", gn.field.typed)
        assertEquals("the keyboard's search key puts the keyboard away", 1, gn.field.entered)
        assertEquals(1, gn.searchPresses)
        assertEquals(0, gn.otherPresses)
    }

    /** GameNative's results for what was typed ([titles]), and the page of the one opened. */
    private inner class Results(val titles: List<String>, val page: (String) -> FakeGnNode) {
        val gn = FakeGameNative()
        var open: String? = null
        var scrolls = true
        var installs = 0

        fun window(): FakeGnNode {
            open?.let { return page(it) }
            if (gn.field.typed == null) return gn.window()
            val cards = titles.map { title ->
                FakeGnNode(isClickable = true, onClick = { open = title; true }, children = GameNativeTrees.card(title, false).children)
            }
            return FakeGnNode(children = listOf(FakeGnNode(isScrollable = scrolls, isList = true, children = cards)))
        }

        fun install(title: String) = FakeGnNode(
            children = listOf(
                FakeGnNode(description = "Back", isClickable = true),
                FakeGnNode(text = title),
                FakeGnNode(isClickable = true, onClick = { installs++; true }, children = listOf(FakeGnNode(text = "Install"))),
                FakeGnNode(text = "Install"),
            ),
        )
    }

    private fun installing(results: Results) =
        run(GameNativeSearch("Hades™", labels, 0, install = true), { listOf(full(results.window())) })

    /** Install in Lumen goes as far as GameNative's own question (user, 2026-12-15). */
    @Test
    fun installOpensTheGamesPageAndPressesItsInstallOnce() {
        lateinit var results: Results
        results = Results(listOf("Hades", "Hades II")) { results.install(it) }
        assertEquals(Step.Done(true, "Install pressed"), installing(results))
        assertEquals("Hades", results.open)
        assertEquals(1, results.installs)
    }

    /** Cuphead was typed and then left there: one result fits on screen, and such a list doesn't scroll (user, 2026-12-15). */
    @Test
    fun aResultThatFitsOnScreenIsOpenedToo() {
        lateinit var results: Results
        results = Results(listOf("Hades")) { results.install(it) }.also { it.scrolls = false }
        assertEquals(Step.Done(true, "Install pressed"), installing(results))
        assertEquals(1, results.installs)
    }

    @Test
    fun withoutOneSureResultNothingIsOpened() {
        lateinit var results: Results
        results = Results(listOf("Hades", "HADES")) { results.install(it) }
        assertEquals(Step.Done(true, "no single result"), installing(results))
        assertNull(results.open)
        results = Results(listOf("Hades II")) { results.install(it) }
        assertEquals(Step.Done(true, "no single result"), installing(results))
        assertNull(results.open)
    }

    @Test
    fun aGameThatTurnsOutInstalledIsNotPressed() {
        val results = Results(listOf("Hades")) { GameNativeTrees.page(it, installed = true) }
        assertEquals(Step.Done(true, "no Install"), installing(results))
    }

    @Test
    fun itWaitsForGameNativeToComeToTheFront() {
        val gn = FakeGameNative()
        var looks = 0
        val step = run(GameNativeSearch("Hades", labels, 0), { listOf(full(gn.window())) }, front = { ++looks > 4 })

        assertTrue(step is Step.Done && step.typed)
        assertEquals("Hades", gn.field.typed)
    }

    @Test
    fun aGamePageLeftOpenIsSteppedBackFrom() {
        val gn = FakeGameNative().apply { onPage = true }
        val step = run(GameNativeSearch("Hades", labels, 0), { listOf(full(gn.window())) }, onBack = { gn.onPage = false })

        assertTrue(step is Step.Done && step.typed)
        assertEquals(0, gn.otherPresses)
    }

    @Test
    fun aDialogStopsItWithNothingPressed() {
        val gn = FakeGameNative()
        val conflict = FakeGnNode(children = listOf(FakeGnNode(text = "Keep local", isClickable = true)))
        val step = run(GameNativeSearch("Hades", labels, 0), { listOf(dialog(conflict), full(gn.window())) })

        assertEquals(Step.Done(false, "a dialog is open"), step)
        assertEquals(0, gn.searchPresses)
        assertNull(gn.field.typed)
    }

    @Test
    fun withoutASearchButtonItGivesUpInTime() {
        val step = run(GameNativeSearch("Hades", labels, 0), { listOf(full(FakeGnNode(children = listOf(FakeGnNode(text = "Loading"))))) })

        assertEquals(Step.Done(false, "timed out"), step)
    }

    @Test
    fun gameNativeLeavingTheFrontStopsIt() {
        val gn = FakeGameNative()
        var looks = 0
        // in front for one look (before the search bar opens), then gone
        val step = run(GameNativeSearch("Hades", labels, 0), { listOf(full(gn.window())) }, front = { ++looks <= 1 })

        assertEquals(Step.Done(false, "GameNative left the front"), step)
        assertFalse(gn.field.typed != null)
    }
}
