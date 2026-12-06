package dev.odinportal.lumen.core.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoonlightShortcutTest {
    private val hostUuid = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"

    @Test
    fun parsesPinnedGameShortcut() {
        val app = MoonlightSource.parsePinnedShortcut("${hostUuid}881448767", "Steam Big Picture (<paired-host>)")

        assertEquals(MoonlightSource.PinnedApp(hostUuid, "<paired-host>", "881448767", "Steam Big Picture"), app)
    }

    @Test
    fun keepsParenthesesInsideAppNames() {
        val app = MoonlightSource.parsePinnedShortcut("${hostUuid}12", "Game (Remastered) (Desk PC)")

        assertEquals("Game (Remastered)", app?.appName)
        assertEquals("Desk PC", app?.hostName)
    }

    @Test
    fun skipsHostOnlyAndForeignShortcuts() {
        assertNull(MoonlightSource.parsePinnedShortcut(hostUuid, "Desk PC"))
        assertNull(MoonlightSource.parsePinnedShortcut("not-a-uuid-at-all-but-long-enough-xx12", "X (Y)"))
        assertNull(MoonlightSource.parsePinnedShortcut("${hostUuid}abc", "X (Y)"))
    }

    @Test
    fun intentExtrasWinOverIdAndLabelAndCarryHdr() {
        val fields = MoonlightSource.ShortcutFields(
            packageName = "com.limelight",
            id = "opaque-id",
            label = "Label Name (Label PC)",
            intentExtras = mapOf("UUID" to hostUuid, "Name" to "Desk PC", "AppId" to "42", "AppName" to "Cyberpunk", "HDR" to "true"),
        )

        assertEquals(MoonlightSource.PinnedApp(hostUuid, "Desk PC", "42", "Cyberpunk", hdr = true), MoonlightSource.parseShortcut(fields))
    }

    @Test
    fun missingIntentExtrasFallBackToIdAndLabel() {
        val fields = MoonlightSource.ShortcutFields("com.limelight", "${hostUuid}12", "Desktop (Desk PC)", emptyMap())

        assertEquals(MoonlightSource.PinnedApp(hostUuid, "Desk PC", "12", "Desktop", hdr = false), MoonlightSource.parseShortcut(fields))
    }

    @Test
    fun hostShortcutExtrasWithoutAppIdAreNotAGame() {
        val fields = MoonlightSource.ShortcutFields("com.limelight", hostUuid, "Desk PC", mapOf("UUID" to hostUuid, "Name" to "Desk PC"))

        assertNull(MoonlightSource.parseShortcut(fields))
    }

    @Test
    fun entryCarriesTrampolineExtrasAndPosterArtwork() {
        val entry = MoonlightSource.entry(hostUuid, "Desk PC", "5", "Desktop", hdr = true)

        assertEquals("moonlight:$hostUuid:5", entry.id)
        assertEquals("content://poster.com.limelight/boxart/$hostUuid/5", entry.artwork.coverUri)
        assertEquals(
            mapOf("UUID" to hostUuid, "Name" to "Desk PC", "AppId" to "5", "AppName" to "Desktop", "HDR" to "true"),
            entry.launchExtras,
        )
    }
}
