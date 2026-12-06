package dev.odinportal.lumen.core.diagnostics

import java.io.IOException
import java.time.LocalTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RecentLogTest {
    @After
    fun tearDown() = RecentLog.clear()

    @Test
    fun `keeps the newest lines up to its capacity`() {
        RecentLog.clear()
        repeat(RecentLog.CAPACITY + 10) { RecentLog.record('W', "LumenTest", "warning $it", at = LocalTime.of(9, 5, 7)) }
        val lines = RecentLog.lines()
        assertEquals(RecentLog.CAPACITY, lines.size)
        assertEquals("09:05:07 W LumenTest: warning 10", lines.first())
        assertEquals("09:05:07 W LumenTest: warning ${RecentLog.CAPACITY + 9}", lines.last())
    }

    @Test
    fun `an error adds only its class, never its message`() {
        RecentLog.clear()
        RecentLog.record('E', "LumenTest", "Backup not written", IOException("/storage/emulated/0/matth/backup.json denied"), LocalTime.of(10, 0))
        val line = RecentLog.lines().single()
        assertEquals("10:00:00 E LumenTest: Backup not written (IOException)", line)
        assertFalse(line.contains("matth"))
    }
}
