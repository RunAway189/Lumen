package dev.odinportal.lumen.home.shell

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import dev.odinportal.lumen.home.fakes.FakeShell
import dev.odinportal.lumen.home.fakes.fakeGame
import dev.odinportal.lumen.home.media.AmbientMusic
import dev.odinportal.lumen.home.media.AmbientPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** D-4: the shell feeds the background music what it needs: Lumen in front, Play, a paused game, the settings. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AmbientMusicShellTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val calls = mutableListOf<String>()
    private val game = fakeGame(1).copy(packageName = "pkg.one")
    private val shell = FakeShell(games = listOf(game), scope = scope, ambientPlayers = {
        object : AmbientPlayer {
            override fun play(volume: Int) {
                calls += "play $volume"
            }
            override fun setVolume(volume: Int) {
                calls += "volume $volume"
            }
            override fun pause() {
                calls += "pause"
            }
            override fun release() {
                calls += "release"
            }
        }
    })
    private val controller by lazy { ShellController(shell.deps, startWithOnboarding = false) }

    @After
    fun tearDown() = scope.cancel()

    private fun settle(millis: Long = AmbientMusic.SETTLE_MS + 50) {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
    }

    @Test
    fun itPlaysOnTheHomeAtTheMusicVolumeOnByDefault() {
        controller.onLumenResumed()
        settle()
        assertEquals(listOf("play 50"), calls)
        assertTrue(controller.ambient.inputs.enabled)
    }

    @Test
    fun playHoldsItAndItComesBackWhenLumenIsInFrontAgain() {
        controller.onLumenResumed()
        settle()
        controller.launch(game)
        settle(10)
        assertTrue(controller.ambient.inputs.launching)
        assertEquals("pause", calls.last())

        controller.onLumenPaused()
        controller.onLumenStopped()
        settle(10)
        assertFalse(controller.ambient.inputs.inFront)

        controller.onLumenResumed()
        settle()
        assertFalse(controller.ambient.inputs.launching)
        assertEquals("play 50", calls.last())
    }

    @Test
    fun aGamePausedBehindLumenKeepsItQuiet() {
        controller.onLumenResumed()
        settle()
        shell.gamePause.mutablePaused.value = true
        settle(10)
        assertEquals("pause", calls.last())
        shell.gamePause.mutablePaused.value = false
        settle()
        assertEquals("play 50", calls.last())
    }

    @Test
    fun theBatterySaverPausesItAsItPausesSongs() {
        controller.onLumenResumed()
        settle()
        shell.preferences.setBatterySaver(BatterySaver.ON)
        controller.onBattery(50, charging = false)
        settle(10)
        assertEquals("pause", calls.last())
        shell.preferences.setBatterySaver(BatterySaver.OFF)
        controller.onBattery(50, charging = false)
        settle()
        assertEquals("play 50", calls.last())
    }

    @Test
    fun theSwitchAndTheMusicVolumeReachIt() {
        controller.onLumenResumed()
        settle()
        shell.preferences.setMusicVolume(70)
        settle(10)
        assertEquals("volume 70", calls.last())
        shell.preferences.setBackgroundMusic(false)
        settle(10)
        assertEquals("pause", calls.last())
        assertFalse(controller.ambient.inputs.wanted)
        shell.preferences.setBackgroundMusic(true)
        settle()
        assertEquals("play 70", calls.last())
    }
}
