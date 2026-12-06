package dev.odinportal.lumen.home.shell

import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.Integrations
import dev.odinportal.lumen.privileged.PackageRunState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules that tell a game that quit by itself from one the player only left. */
class GameExitTest {
    private fun state(task: Boolean, app: Boolean, child: Boolean) = PackageRunState(task, app, child)

    @Test
    fun gameNativeIsTheHostedRunner() {
        assertTrue(GameExit.isHosted(GameSource.GAMENATIVE, Integrations.GAMENATIVE_PACKAGE))
        assertTrue(GameExit.isHosted(GameSource.ANDROID_NATIVE, Integrations.GAMENATIVE_PACKAGE))
        assertFalse(GameExit.isHosted(GameSource.EMULATION, "com.retroarch"))
        assertFalse(GameExit.isHosted(GameSource.MOONLIGHT, "com.limelight"))
    }

    @Test
    fun anOrdinaryGameRunsWhileItHasATaskAndAProcess() {
        assertEquals(true, GameExit.privileged(state(task = true, app = true, child = false), hosted = false, seenPlaying = false))
        // quit: its process may stay cached, but its task is gone
        assertEquals(false, GameExit.privileged(state(task = false, app = true, child = false), hosted = false, seenPlaying = true))
        // killed in the background: the task is kept for a restart, but nothing of the game runs
        assertEquals(false, GameExit.privileged(state(task = true, app = false, child = false), hosted = false, seenPlaying = true))
        assertEquals(false, GameExit.privileged(state(task = false, app = false, child = false), hosted = false, seenPlaying = false))
    }

    @Test
    fun aGameNativeGameRunsWhileItsOwnProcessesDo() {
        assertEquals(true, GameExit.privileged(state(task = true, app = true, child = true), hosted = true, seenPlaying = false))
        // GameNative finished back to Lumen: its foreground service keeps the process, its task is gone
        assertEquals(false, GameExit.privileged(state(task = false, app = true, child = true), hosted = true, seenPlaying = false))
        // back on its library after the game was seen running
        assertEquals(false, GameExit.privileged(state(task = true, app = true, child = false), hosted = true, seenPlaying = true))
        // its task is there before the game was ever seen: on its way (signing in, syncing saves, booting), so open
        // whatever brought Lumen forward meanwhile (user, 2026-12-05: a false "Couldn't start BALL x PIT")
        assertEquals(true, GameExit.privileged(state(task = true, app = true, child = false), hosted = true, seenPlaying = false))
    }

    /**
     * Regression (user, 2026-12-05: "Couldn't start BALL x PIT / It closed as soon as it opened" while GameNative was
     * still launching it): "Couldn't start" needs the app itself gone, never a runner that stays open or a guess.
     */
    @Test
    fun onlyTheAppGoingAwayIsALaunchThatFailed() {
        assertTrue("no task", GameExit.failedToStart(state(task = false, app = true, child = true), evidence = null))
        assertTrue("force stop or death on screen", GameExit.failedToStart(null, evidence = false))
        assertFalse("GameNative on its library", GameExit.failedToStart(state(task = true, app = true, child = false), evidence = null))
        assertFalse("a process gone behind a task that stays", GameExit.failedToStart(state(task = true, app = false, child = false), evidence = null))
        assertFalse("Lumen's inference alone", GameExit.failedToStart(null, evidence = true))
        assertFalse("nothing known", GameExit.failedToStart(null, evidence = null))
    }

    @Test
    fun lumenComingBackByItselfStraightFromTheGameIsASelfExit() {
        assertTrue(GameExit.selfExit(paused = false, awayInGame = true, broughtBack = false, departure = null))
        assertTrue(GameExit.selfExit(false, true, false, GameDeparture(homeSent = false, leftTo = LeftTo.LUMEN)))
        // the service hadn't seen Lumen's window yet when Lumen resumed
        assertTrue(GameExit.selfExit(false, true, false, GameDeparture(homeSent = false, leftTo = null)))
    }

    @Test
    fun thePlayersOwnWaysBackAreNeverASelfExit() {
        // double-Home or Guide
        assertFalse(GameExit.selfExit(paused = true, awayInGame = true, broughtBack = false, departure = null))
        // Home with Lumen as the home app, Lumen's icon, the Guide fade
        assertFalse(GameExit.selfExit(paused = false, awayInGame = true, broughtBack = true, departure = null))
        // a single Home the service sent to the system
        assertFalse(GameExit.selfExit(false, true, false, GameDeparture(homeSent = true, leftTo = LeftTo.LUMEN)))
        // recents, the system launcher, a notification's app, then Lumen
        assertFalse(GameExit.selfExit(false, true, false, GameDeparture(homeSent = false, leftTo = LeftTo.OTHER)))
        // back from Settings (or anything else) Lumen opened itself
        assertFalse(GameExit.selfExit(paused = false, awayInGame = false, broughtBack = false, departure = null))
    }

    @Test
    fun aPrivilegedLookWinsThenASelfExitThenAndroidsEvidence() {
        assertTrue(GameExit.stillOpen(privileged = true, selfExit = true, evidence = false, paused = false))
        assertFalse(GameExit.stillOpen(privileged = false, selfExit = false, evidence = true, paused = true))
        assertFalse(GameExit.stillOpen(privileged = null, selfExit = true, evidence = true, paused = false))
        assertTrue(GameExit.stillOpen(privileged = null, selfExit = false, evidence = true, paused = false))
        assertFalse(GameExit.stillOpen(privileged = null, selfExit = false, evidence = false, paused = true))
        // no usage access: only a paused game is known open
        assertTrue(GameExit.stillOpen(privileged = null, selfExit = false, evidence = null, paused = true))
        assertFalse(GameExit.stillOpen(privileged = null, selfExit = false, evidence = null, paused = false))
    }
}
