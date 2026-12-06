package dev.odinportal.lumen.home.ui

import android.app.Application
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.PathParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The stores' marks: every arc survives parsing, and each mark stays inside its 24-unit box (no broken Epic Games mark). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class StoreMarksTest {
    private fun arcs(data: String) = PathParser().parsePathString(data).toNodes().filterIsInstance<PathNode.RelativeArcTo>()

    @Test
    fun arcFlagsRunIntoTheNextNumberAreReadAsFlags() {
        assertEquals("a 1.708 1.708 0 0 1 .591 .108", expandArcFlags("a1.708 1.708 0 01.591.108"))
        val arc = arcs("M0 0" + expandArcFlags("a1.708 1.708 0 01.591.108")).single()
        assertEquals(1.708f, arc.horizontalEllipseRadius)
        assertTrue(arc.isPositiveArc)
        assertEquals(0.591f, arc.arcStartDx)
        assertEquals(0.108f, arc.arcStartDy)
        // a flag followed by a negative number, and two arcs in a row
        assertEquals(2, arcs("M0 0" + expandArcFlags("a1.247 1.247 0 00-.308-.195 1.247 1.247 0 01-.524.307")).size)
    }

    @Test
    fun pathsWithoutArcsAreUnchangedInShape() {
        val steam = StoreMarks.pathFor("Steam")!!
        assertEquals(PathParser().parsePathString(steam).toNodes(), PathParser().parsePathString(expandArcFlags(steam)).toNodes())
    }

    @Test
    fun epicGamesKeepsEveryArc() {
        val epic = StoreMarks.pathFor("Epic Games")!!
        // each "a" in the minified path starts at least one arc; none may be lost
        val written = Regex("[aA]").findAll(epic).count()
        assertTrue(arcs(expandArcFlags(epic)).size >= written)
    }

    @Test
    fun everyMarkStaysInsideItsBox() {
        listOf("Steam", "Epic Games", "GOG", "Xbox", "Microsoft Store", "EA app", "Origin", "Ubisoft Connect", "Uplay", "Blizzard Shop", "itch.io").forEach { store ->
            val data = StoreMarks.pathFor(store)
            assertNotNull(store, data)
            val bounds = outline(PathParser().parsePathString(expandArcFlags(data!!)).toPath())
            assertTrue("$store: $bounds", bounds.left >= -0.1f && bounds.top >= -0.1f && bounds.right <= 24.1f && bounds.bottom <= 24.1f)
            assertTrue("$store fills its box: $bounds", bounds.height > 20f || bounds.width > 20f)
        }
    }

    @Test
    fun storesWithoutAMarkGetNone() {
        listOf("IndieGala", "Fanatical", "Humble Store", "GreenManGaming", "Gamesplanet").forEach { assertEquals(it, null, StoreMarks.pathFor(it)) }
    }
}
