package dev.odinportal.lumen.core.library

import dev.odinportal.lumen.core.library.GameNativeSyncParser.Entry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameNativeSyncParserTest {
    private val fixture = File(checkNotNull(javaClass.classLoader!!.getResource("gamenative-frontend-sync")).toURI())

    private fun parseFixture(): List<Entry> = fixture.walkTopDown()
        .filter { it.isFile }
        .mapNotNull { GameNativeSyncParser.parse(it.name, it.readText()) }
        .toList()

    @Test
    fun parsesEveryStoreExtensionIntoTitleSourceAndId() {
        val entries = GameNativeSyncParser.dedupe(parseFixture()).sortedBy { it.title }

        assertEquals(
            listOf(
                Entry("Control", "EPIC", 42),
                Entry("Cyberpunk 2077", "GOG", 1207658924),
                Entry("Doom_ The Dark Ages (Custom)", "CUSTOM_GAME", 1000123),
                Entry("Hades II", "STEAM", 1145350),
                Entry("Persona 5 Royal", "STEAM", 1687950),
                Entry("Stardew Valley", "STEAM", 413150),
            ),
            entries,
        )
    }

    @Test
    fun steamGameMirroredAsPcgameIsDroppedInFavourOfSteam() {
        val entries = GameNativeSyncParser.dedupe(parseFixture()).filter { it.appId == 1687950 }

        assertEquals(listOf(Entry("Persona 5 Royal", "STEAM", 1687950)), entries)
    }

    @Test
    fun unmappedGogIdZeroAndNonNumericContentAreSkipped() {
        assertNull(GameNativeSyncParser.parse("The Witcher 3_ Wild Hunt.gog", "0"))
        assertNull(GameNativeSyncParser.parse("Broken.epic", "not an id"))
    }

    @Test
    fun ignoresUnknownExtensionsAndEmptyTitles() {
        assertNull(GameNativeSyncParser.parse("notes.txt", "123"))
        assertNull(GameNativeSyncParser.parse("noextension", "123"))
        assertNull(GameNativeSyncParser.parse(".steam", "123"))
    }

    @Test
    fun toleratesWhitespaceBomAndUppercaseExtensions() {
        assertEquals(Entry("Hades II", "STEAM", 1145350), GameNativeSyncParser.parse("Hades II.STEAM", "\uFEFF 1145350\r\n"))
        assertEquals(Entry("Some Game", "EA", 77), GameNativeSyncParser.parse("Some Game.ea", "77"))
        assertEquals(Entry("Some Game", "UBISOFT", 78), GameNativeSyncParser.parse("Some Game.ubisoft", "78"))
        assertEquals(Entry("Some Game", "AMAZON", 79), GameNativeSyncParser.parse("Some Game.amazon", "79"))
    }

    @Test
    fun keepsDotsInsideTitles() {
        assertEquals(Entry("S.T.A.L.K.E.R. 2", "STEAM", 1643320), GameNativeSyncParser.parse("S.T.A.L.K.E.R. 2.steam", "1643320"))
    }

    @Test
    fun `a colon GameNative wrote as an underscore is shown again`() {
        assertEquals("Ori and the Blind Forest: Definitive Edition", GameNativeSyncParser.displayTitle("Ori and the Blind Forest_ Definitive Edition"))
        assertEquals("Brotato", GameNativeSyncParser.displayTitle("Brotato"))
        assertEquals("Snake_Case", GameNativeSyncParser.displayTitle("Snake_Case"))
    }
}
