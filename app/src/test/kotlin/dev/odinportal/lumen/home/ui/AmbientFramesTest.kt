package dev.odinportal.lumen.home.ui

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.mutableFloatStateOf
import dev.odinportal.lumen.home.theme.LumenMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientFramesTest {
    /** A display's vsync on the test's virtual time: every frame asked for is counted. */
    private class VsyncClock(private val hz: Float, private val scheduler: TestCoroutineScheduler) : MonotonicFrameClock {
        var frames = 0
        private val periodNanos = (1_000_000_000.0 / hz)

        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            val nowNanos = scheduler.currentTime * 1_000_000L
            val vsync = (Math.floor(nowNanos / periodNanos) + 1) * periodNanos
            val wakeMillis = Math.ceil(vsync / 1_000_000.0).toLong()
            delay(wakeMillis - scheduler.currentTime)
            frames++
            return onFrame(vsync.toLong())
        }
    }

    private fun run(hz: Float, expectedFps: Int) = runTest {
        val clock = VsyncClock(hz, testScheduler)
        val motion = LumenMotion(reduced = false, refreshHz = mutableFloatStateOf(hz))
        val steps = mutableListOf<Long>()
        val job = launch(clock) { ambientFrames(motion) { steps += it } }
        testScheduler.advanceTimeBy(2_000)
        job.cancel()
        // as many steps as the ambient rate, give or take one, each one step apart
        assertTrue("steps in 2 s at $hz Hz: ${steps.size}", steps.size in (2 * expectedFps - 1)..(2 * expectedFps + 1))
        val stepMillis = 1_000f / expectedFps
        val frameMillis = 1_000f / hz
        steps.zipWithNext { a, b -> b - a }.forEach {
            assertTrue("step gaps at $hz Hz: ${steps.zipWithNext { a, b -> b - a }}", it >= stepMillis - frameMillis && it <= stepMillis + frameMillis)
        }
        // and the loop asks for only the frames it draws (it used to ask for every vsync: 240 at 120 Hz)
        assertTrue("frames asked for in 2 s at $hz Hz: ${clock.frames}", clock.frames <= steps.size + 2)
    }

    @Test
    fun at120HzTheLoopStepsAt40FpsAndWakesOnlyForThoseFrames() = run(120f, 40)

    @Test
    fun at60HzTheLoopStepsAt30FpsAndWakesOnlyForThoseFrames() = run(60f, 30)
}
