package dev.odinportal.lumen.home.screens

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Selene's tap: 10 s of the clip. */
internal const val SCRUB_TAP_MILLIS = 10_000L

/** Selene's keyboard rule: no repeat for this long means the button was let go. */
internal const val SCRUB_LET_GO_MILLIS = 330L

/** After the glide, the spot waits this long for Y, then is gone to anyway. */
internal const val SCRUB_WAIT_MILLIS = 5_000L

/**
 * Selene's clip scrub (`CapturesScreen` SeekPress / ScrubStep / WaitAtSpot), driven by Lumen's presses and repeats: a
 * press jumps 10 s at once; held (the repeats start), the spot glides from there, faster the longer it's held
 * (max(8 s, length / 25) of clip a second, times 1 + the seconds held); let go (no repeat for 330 ms), the spot waits
 * with "Y Jump here": Y or 5 s go to it, B leaves it, a tap moves it 10 s, holding again glides on from it. Times are
 * passed in, so it is a plain state holder.
 */
@Stable
internal class ClipScrub {
    /** Gliding while the button is held. */
    var scrubbing by mutableStateOf(false)
        private set

    /** Let go: the spot is shown, waiting for Y. */
    var pending by mutableStateOf(false)
        private set

    /** The spot, in ms of the clip. */
    var positionMillis by mutableLongStateOf(0L)
        private set

    val active: Boolean get() = scrubbing || pending

    private var direction = 0
    private var startedAt = 0L
    private var lastTick = 0L
    private var lastRepeat = 0L
    private var pendingSince = 0L

    private fun clamp(at: Long, lengthMillis: Long): Long = at.coerceIn(0L, maxOf(0L, lengthMillis - 500L))

    /**
     * A Left / Right ([forward]) press or repeat. Returns where the player should jump to at once (a tap with no spot
     * waiting), or null when the scrub took it.
     */
    fun press(forward: Boolean, isRepeat: Boolean, now: Long, playerAt: Long, lengthMillis: Long): Long? {
        val dir = if (forward) 1 else -1
        if (isRepeat) {
            if (!scrubbing) {
                positionMillis = clamp(if (pending) positionMillis else playerAt, lengthMillis)
                pending = false
                scrubbing = true
                direction = dir
                startedAt = now
                lastTick = now
            }
            lastRepeat = now
            return null
        }
        if (scrubbing) waitAtSpot(now)
        if (pending) {
            positionMillis = clamp(positionMillis + dir * SCRUB_TAP_MILLIS, lengthMillis)
            pendingSince = now
            return null
        }
        return clamp(playerAt + dir * SCRUB_TAP_MILLIS, lengthMillis)
    }

    /** A frame: the glide moves on, or ends when the button was let go; a spot left waiting is gone to after 5 s (returned). */
    fun step(now: Long, lengthMillis: Long): Long? {
        if (scrubbing) {
            if (now - lastRepeat > SCRUB_LET_GO_MILLIS) {
                waitAtSpot(now)
                return null
            }
            val dt = (now - lastTick).coerceAtLeast(0L)
            lastTick = now
            val heldSeconds = (now - startedAt) / 1000.0
            val speed = maxOf(8_000.0, lengthMillis / 25.0) * (1 + heldSeconds) / 1000.0 // ms of clip per ms held
            positionMillis = clamp(positionMillis + (direction * speed * dt).toLong(), lengthMillis)
            return null
        }
        if (pending && now - pendingSince >= SCRUB_WAIT_MILLIS) return jump()
        return null
    }

    /** Y: go to the waiting spot now. Null when nothing waits. */
    fun jump(): Long? {
        if (!pending) return null
        pending = false
        return positionMillis
    }

    /** B: forget the waiting spot. False when nothing waited (B then does its usual thing). */
    fun leave(): Boolean {
        if (!active) return false
        scrubbing = false
        pending = false
        return true
    }

    fun reset() {
        scrubbing = false
        pending = false
    }

    private fun waitAtSpot(now: Long) {
        scrubbing = false
        pending = true
        pendingSince = now
    }
}
