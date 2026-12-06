package dev.odinportal.lumen.core.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ES-DE's gamelist.xml read leniently, and its entries matched to Lumen's ROMs. */
class EsDeImportTest {
    private val sample = """
        <?xml version="1.0"?>
        <alternativeEmulator><label>DuckStation (Standalone)</label></alternativeEmulator>
        <gameList>
            <folder><path>./Multi</path><name>Multi</name><favorite>true</favorite></folder>
            <game>
                <path>./Crash Bandicoot (USA).chd</path>
                <name>Crash Bandicoot</name>
                <favorite>true</favorite>
                <playcount>4</playcount>
                <lastplayed>20240101T120000</lastplayed>
            </game>
            <game id="123" source="ScreenScraper">
                <path>./Tomb &amp; Raider.chd</path>
                <name>Tomb &amp; Raider &#233; &#x263A;</name>
                <hidden>true</hidden>
            </game>
            <!-- <game><path>./commented.chd</path><favorite>true</favorite></game> -->
            <game><path>./R&D.chd</path><favorite>TRUE</favorite></game>
            <game><name>No path</name><favorite>true</favorite></game>
            <game/>
            <game><path><![CDATA[./Odd <name>.chd]]></path></game>
        </gameList>
    """.trimIndent()

    @Test
    fun gamesAreReadWithTheirFlagsAndMissingFieldsAreFine() {
        val games = EsDeGamelist.parse(sample)
        assertEquals(listOf("./Crash Bandicoot (USA).chd", "./Tomb & Raider.chd", "./R&D.chd", "./Odd <name>.chd"), games.map { it.path })
        assertEquals(EsDeGame("./Crash Bandicoot (USA).chd", "Crash Bandicoot", favorite = true, hidden = false), games[0])
        assertEquals("Tomb & Raider é ☺", games[1].name)
        assertTrue(games[1].hidden)
        assertFalse(games[1].favorite)
        // a stray & keeps the entry
        assertTrue(games[2].favorite)
        assertEquals(null, games[2].name)
        assertFalse(games[3].favorite)
    }

    @Test
    fun anythingThatIsNotAGamelistGivesNothing() {
        assertTrue(EsDeGamelist.parse("").isEmpty())
        assertTrue(EsDeGamelist.parse("not xml at all <game>").isEmpty())
        assertTrue(EsDeGamelist.parse(byteArrayOf()).isEmpty())
    }

    @Test
    fun encodingsAreHonoured() {
        val xml = "<gameList><game><path>./Pokémon.gba</path><favorite>true</favorite></game></gameList>"
        val expected = "./Pokémon.gba"
        // UTF-8 with and without a byte-order mark
        assertEquals(expected, EsDeGamelist.parse(xml.toByteArray(Charsets.UTF_8)).single().path)
        assertEquals(expected, EsDeGamelist.parse(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + xml.toByteArray()).single().path)
        // UTF-16 with its mark
        assertEquals(expected, EsDeGamelist.parse(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + xml.toByteArray(Charsets.UTF_16LE)).single().path)
        // a declared Latin-1 file
        val latin = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>$xml"
        assertEquals(expected, EsDeGamelist.parse(latin.toByteArray(Charsets.ISO_8859_1)).single().path)
        // undeclared but not UTF-8: read as Windows-1252 rather than lost
        assertEquals(expected, EsDeGamelist.parse(xml.toByteArray(Charsets.ISO_8859_1)).single().path)
    }

    private fun rom(file: String, system: String = "psx", favourite: Boolean = false, hidden: Boolean = false, folder: String = "") =
        EsDeRom(GameIds.rom(system, "primary:ROMs/$system/$folder$file"), system, "primary:ROMs/$system/$folder$file", favourite, hidden)

    @Test
    fun entriesMatchBySystemAndFileNameAndOnlyAddFlags() {
        val crash = rom("Crash Bandicoot (USA).chd")
        val tomb = rom("tomb & raider.chd")
        val already = rom("Spyro.chd", favourite = true, hidden = true)
        val snes = rom("Crash Bandicoot (USA).chd", system = "snes")
        val lists = mapOf(
            // ES-DE's ps1 folder is Lumen's psx system
            "ps1" to listOf(
                EsDeGame("./Crash Bandicoot (USA).chd", null, favorite = true, hidden = false),
                EsDeGame("./Tomb & Raider.chd", null, favorite = false, hidden = true),
                EsDeGame("./Spyro.chd", null, favorite = true, hidden = true),
                EsDeGame("./Not in Lumen.chd", null, favorite = true, hidden = true),
                // a favourite taken away in ES-DE doesn't take it away in Lumen
            ),
            "unknownsystem" to listOf(EsDeGame("./Crash Bandicoot (USA).chd", null, favorite = true, hidden = true)),
        )
        val plan = EsDeMatcher.plan(lists, listOf(crash, tomb, already, snes))
        assertEquals(listOf(crash.id), plan.favourites)
        assertEquals(listOf(tomb.id), plan.hidden)
        assertEquals(3, plan.matched)
    }

    @Test
    fun theSameNameInTwoFoldersIsDecidedByThePath() {
        val usa = rom("Game.chd", folder = "USA/")
        val jpn = rom("Game.chd", folder = "Japan/")
        val plan = EsDeMatcher.plan(mapOf("psx" to listOf(EsDeGame("./Japan/Game.chd", null, favorite = true, hidden = false))), listOf(usa, jpn))
        assertEquals(listOf(jpn.id), plan.favourites)
        // a Windows-style or unplaceable path still matches by name
        val both = EsDeMatcher.plan(mapOf("psx" to listOf(EsDeGame(".\\Elsewhere\\Game.chd", null, favorite = true, hidden = false))), listOf(usa, jpn))
        assertEquals(setOf(usa.id, jpn.id), both.favourites.toSet())
    }
}
