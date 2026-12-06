package dev.odinportal.lumen.home.launch

import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.home.launch.RevealGate.Next
import org.junit.Assert.assertEquals
import org.junit.Test

/** The cover's reveal decision with made-up signals: looks, frames and the device's media sound. */
class RevealGateTest {
    private val gameNative = { RevealGate(RevealRules.forRunner(GameSource.GAMENATIVE, "app.gamenative")) }

    @Test
    fun gameSoundRevealsAGameNativeGameAtOnceThoughItsIntroIsDark() {
        // Cult of the Lamb: the X server view is up, the studio logos play on black with their music
        val gate = gameNative()
        gate.sound(false)
        assertEquals(Next.WAIT, gate.look(Look.LOADING, 0))
        assertEquals(Next.LOOK_AT_FRAME, gate.look(Look.READY, 10_000))
        assertEquals(Next.WAIT, gate.frame(false))
        gate.sound(true)
        assertEquals(Next.GAME, gate.look(Look.READY, 10_150))
    }

    @Test
    fun soundBehindTheRunnersOwnScreensRevealsNothing() {
        val gate = gameNative()
        gate.sound(false)
        gate.sound(true)
        assertEquals(Next.WAIT, gate.look(Look.LOADING, 1_000))
    }

    @Test
    fun soundAlreadyPlayingWhenTheLaunchStartedIsNotTheGame() {
        // the player's music, or Lumen's own launch sound, never goes quiet: only the picture or the cap reveal
        val gate = gameNative()
        gate.sound(true)
        assertEquals(Next.LOOK_AT_FRAME, gate.look(Look.READY, 0))
        gate.sound(true)
        assertEquals(Next.LOOK_AT_FRAME, gate.look(Look.READY, 1_000))
    }

    @Test
    fun soundThatStopsAndStartsAgainCounts() {
        val gate = gameNative()
        gate.sound(true)
        gate.sound(false)
        gate.sound(true)
        assertEquals(Next.GAME, gate.look(Look.READY, 0))
    }

    @Test
    fun aSilentGameIsRevealedAFewSecondsAfterItsWindowIsUp() {
        val gate = gameNative()
        gate.sound(false)
        assertEquals(Next.LOOK_AT_FRAME, gate.look(Look.READY, 20_000))
        assertEquals(Next.WAIT, gate.frame(false))
        assertEquals(Next.LOOK_AT_FRAME, gate.look(Look.READY, 20_000 + RevealRule.READY_CAP_MS - 1))
        assertEquals(Next.GAME, gate.look(Look.READY, 20_000 + RevealRule.READY_CAP_MS))
    }

    @Test
    fun theCapCountsFromTheLastTimeTheWindowCameUp() {
        val gate = gameNative()
        gate.sound(false)
        assertEquals(Next.LOOK_AT_FRAME, gate.look(Look.READY, 0))
        assertEquals(Next.WAIT, gate.look(Look.LOADING, 5_000))
        assertEquals(Next.LOOK_AT_FRAME, gate.look(Look.READY, 7_000))
        assertEquals(Next.GAME, gate.look(Look.READY, 7_000 + RevealRule.READY_CAP_MS))
    }

    @Test
    fun twoPicturesInARowRevealAndABlackFrameStartsOver() {
        val gate = gameNative()
        gate.sound(false)
        gate.look(Look.READY, 0)
        assertEquals(Next.WAIT, gate.frame(true))
        assertEquals(Next.WAIT, gate.frame(false))
        assertEquals(Next.WAIT, gate.frame(true))
        assertEquals(Next.GAME, gate.frame(true))
    }

    @Test
    fun aFrameThatCannotBeLookedAtLeavesTheWindowToDecide() {
        val gate = gameNative()
        gate.look(Look.READY, 0)
        assertEquals(Next.GAME, gate.frame(null))
    }

    @Test
    fun aDialogNeedsThePlayer() {
        assertEquals(Next.PLAYER_NEEDED, gameNative().look(Look.NEEDS_PLAYER, 0))
    }

    @Test
    fun aBlackMoonlightStreamWaitsForItsPictureOrItsSound() {
        val gate = RevealGate(RevealRules.forRunner(GameSource.MOONLIGHT, "com.limelight"))
        gate.sound(false)
        assertEquals(Next.LOOK_AT_FRAME, gate.look(Look.READY, 0))
        assertEquals(Next.LOOK_AT_FRAME, gate.look(Look.READY, 60_000))
        gate.sound(true)
        assertEquals(Next.GAME, gate.look(Look.READY, 60_150))
    }

    @Test
    fun emulatorsAndAndroidGamesRevealOnSoundAndAfterTheCapToo() {
        for (source in listOf(GameSource.EMULATION, GameSource.ANDROID_NATIVE, GameSource.DROIDDECK)) {
            val rule = RevealRules.forRunner(source, "com.retroarch.aarch64")
            val silent = RevealGate(rule).apply { sound(false) }
            assertEquals(Next.LOOK_AT_FRAME, silent.look(rule.look(WindowScan(true, false, false, 0, 0), 0), 0))
            assertEquals(Next.GAME, silent.look(Look.READY, RevealRule.READY_CAP_MS))
            val loud = RevealGate(rule).apply { sound(false); sound(true) }
            assertEquals(Next.GAME, loud.look(Look.READY, 0))
        }
    }
}
