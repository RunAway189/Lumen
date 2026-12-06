package dev.odinportal.lumen.home.screens

import org.junit.Assert.assertEquals
import org.junit.Test

/** QA 2026-12-05: "23 Oct, 2013" had a stray comma. Release dates read day first, without one, wherever they came from. */
class ReleaseDayTest {
    @Test
    fun steamsDayFirstDateLosesItsComma() {
        assertEquals("23 Oct 2013", releaseDay("23 Oct, 2013"))
        assertEquals("5 May 2022", releaseDay("5 May, 2022"))
    }

    @Test
    fun igdbsMonthFirstDateTurnsDayFirst() {
        assertEquals("23 Oct 2013", releaseDay("Oct 23, 2013"))
    }

    @Test
    fun aTidyDateOrAnythingElseStaysAsItCame() {
        assertEquals("23 Oct 2013", releaseDay("23 Oct 2013"))
        assertEquals("Coming soon", releaseDay("Coming soon"))
        assertEquals("Q4 2026", releaseDay("Q4 2026"))
        assertEquals("2013", releaseDay("2013"))
    }
}
