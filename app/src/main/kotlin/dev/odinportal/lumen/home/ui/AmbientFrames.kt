package dev.odinportal.lumen.home.ui

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import dev.odinportal.lumen.home.theme.LumenMotion
import kotlinx.coroutines.delay

/**
 * An ambient loop (DESIGN_SYSTEM §12): [onStep] gets the milliseconds since the loop started, once per ambient step
 * ([LumenMotion.ambientFps], a share of the display rate: 40 fps at 120 Hz, 30 at 60 Hz), inside that step's frame.
 * Between steps it sleeps instead of asking for every display frame, so a 40 fps loop on a 120 Hz panel wakes the
 * main thread 40 times a second, not 120. Callers run it only while the loop is allowed (focused, not calm, not
 * reduced motion); cancelling it stops all work.
 */
internal suspend fun ambientFrames(motion: LumenMotion, onStep: (millis: Long) -> Unit): Nothing {
    var start = -1L
    var lastStep = -1L
    while (true) {
        val stepNanos = NANOS_PER_SECOND / motion.ambientFps
        val frameNanos = (motion.frameSeconds * NANOS_PER_SECOND).toLong()
        val now = withInfiniteAnimationFrameNanos { now ->
            if (start < 0) start = now
            // half a frame of slack: vsync times jitter around the step boundaries
            val step = (now - start + frameNanos / 2) / stepNanos
            if (step != lastStep) {
                lastStep = step
                onStep((now - start) / NANOS_PER_MILLI)
            }
            now
        }
        // wake three quarters of a display frame before the next step, so the frame awaited next is that step's (the
        // quarter frame is margin on the early side; a late frame callback still leaves most of a frame on the other)
        val sleepNanos = start + (lastStep + 1) * stepNanos - frameNanos * 3 / 4 - now
        if (sleepNanos > 0) delay((sleepNanos + NANOS_PER_MILLI - 1) / NANOS_PER_MILLI)
    }
}

private const val NANOS_PER_SECOND = 1_000_000_000L
private const val NANOS_PER_MILLI = 1_000_000L
