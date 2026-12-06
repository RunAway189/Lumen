package dev.odinportal.lumen.core.metadata

import dev.odinportal.lumen.core.metadata.TitleMatcher.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitleMatcherTest {
    @Test
    fun punctuationCaseAndTrademarksDoNotMatter() {
        val candidates = listOf(Candidate("1", "DARK SOULS™: REMASTERED"), Candidate("2", "DARK SOULS™ III"))

        assertEquals("1", TitleMatcher.select("Dark Souls Remastered", candidates))
        assertEquals("2", TitleMatcher.select("dark souls iii", candidates))
    }

    @Test
    fun sequelsDlcAndSoundtracksAreNotTheBaseGame() {
        val candidates = listOf(
            Candidate("10", "Hades II"),
            Candidate("11", "Hades II Soundtrack"),
            Candidate("12", "Persona 3 Reload - Persona 5 Royal Persona Set 1"),
        )

        assertNull(TitleMatcher.select("Hades", candidates))
        assertNull(TitleMatcher.select("Persona 5 Royal", candidates))
    }

    @Test
    fun editionSuffixIsIgnoredWhenUnique() {
        assertEquals("5", TitleMatcher.select("The Witcher 3: Wild Hunt", listOf(Candidate("5", "The Witcher 3: Wild Hunt - Complete Edition"))))
        assertEquals("6", TitleMatcher.select("Control Ultimate Edition", listOf(Candidate("6", "Control"))))
    }

    @Test
    fun ambiguityIsNoMatch() {
        val candidates = listOf(Candidate("1", "Doom"), Candidate("2", "DOOM"))

        assertNull(TitleMatcher.select("Doom", candidates))
    }

    @Test
    fun nearSpellingMatchesAboveThresholdOnly() {
        assertEquals("7", TitleMatcher.select("Stardew Valey", listOf(Candidate("7", "Stardew Valley"))))
        assertNull(TitleMatcher.select("Stardew Village", listOf(Candidate("7", "Stardew Valley"))))
    }

    @Test
    fun nearSpellingNeverCrossesNumbers() {
        assertNull(TitleMatcher.select("Persona 4 Golden", listOf(Candidate("1", "Persona 3 Golden"))))
        assertNull(TitleMatcher.select("Final Fantasy VII", listOf(Candidate("2", "Final Fantasy VIII"))))
    }

    @Test
    fun accentsAreFolded() {
        assertEquals("3", TitleMatcher.select("Pokemon Legends", listOf(Candidate("3", "Pokémon Legends"))))
    }

    @Test
    fun plainerDropsTagsMarksAndStoreSuffixButKeepsYear() {
        assertEquals("Hades", TitleMatcher.plainer("Hades [GOG]"))
        assertEquals("DOOM (2016)", TitleMatcher.plainer("DOOM (2016)"))
        assertEquals("Control", TitleMatcher.plainer("Control™ (Steam)"))
        assertEquals("Cyberpunk 2077", TitleMatcher.plainer("Cyberpunk 2077 - GOG Edition"))
    }

    @Test
    fun emptyTitleNeverMatches() {
        assertNull(TitleMatcher.select("  ", listOf(Candidate("1", "Anything"))))
    }
}
