package dev.odinportal.lumen.privileged

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientLifecycleTest {
    private val events = mutableListOf<String>()
    private var timeoutAction: (() -> Unit)? = null
    private var scheduledDelay = -1L
    private var timeoutCancelled = false
    private val lifecycle = ClientLifecycle(
        schedule = { delay, action ->
            scheduledDelay = delay
            timeoutAction = action
            ClientLifecycle.Cancel { timeoutCancelled = true }
        },
        release = { events += "release" },
        exit = { events += "exit" },
    )

    @Test
    fun theClientDyingReleasesThenExits() {
        lifecycle.start()
        val token = FakeToken()
        lifecycle.attach(token)
        assertTrue(events.isEmpty())

        token.die()

        assertEquals(listOf("release", "exit"), events)
    }

    @Test
    fun noClientWithinTheTimeoutExitsWithNothingToRelease() {
        lifecycle.start()
        assertEquals(ClientLifecycle.ATTACH_TIMEOUT_MILLIS, scheduledDelay)

        timeoutAction!!.invoke()

        assertEquals(listOf("exit"), events)
    }

    @Test
    fun attachingCancelsTheTimeoutAndALateTimeoutDoesNothing() {
        lifecycle.start()
        lifecycle.attach(FakeToken())
        assertTrue(timeoutCancelled)

        timeoutAction!!.invoke()

        assertTrue(events.isEmpty())
    }

    @Test
    fun aLaterClientReplacesTheEarlierOneWhoseDeathNoLongerEndsTheHelper() {
        lifecycle.start()
        val first = FakeToken()
        val second = FakeToken()
        lifecycle.attach(first)
        lifecycle.attach(second)
        assertTrue(first.unlinked)

        first.die()
        assertTrue(events.isEmpty())

        second.die()
        assertEquals(listOf("release", "exit"), events)
    }

    @Test
    fun theSameClientAttachingAgainKeepsItsLink() {
        val token = FakeToken()
        lifecycle.attach(token)
        lifecycle.attach(token)
        assertFalse(token.unlinked)
        assertEquals(1, token.links)

        token.die()
        assertEquals(listOf("release", "exit"), events)
    }

    @Test
    fun aClientAlreadyDeadWhenItAttachesEndsTheHelper() {
        val token = FakeToken(alive = false)
        lifecycle.attach(token)
        assertEquals(listOf("release", "exit"), events)
    }

    @Test
    fun destroyWithALiveClientExitsAndLeavesTheReleaseToLumen() {
        lifecycle.attach(FakeToken())
        lifecycle.destroy()
        assertEquals(listOf("exit"), events)
    }

    @Test
    fun destroyAfterTheClientDiedReleasesFirst() {
        val token = FakeToken()
        lifecycle.attach(token)
        // Shizuku's destroy can arrive before the helper's own death notice
        token.alive = false
        lifecycle.destroy()
        assertEquals(listOf("release", "exit"), events)

        token.die()
        assertEquals(listOf("release", "exit"), events)
    }

    @Test
    fun destroyWithNoClientReleasesAndExitsOnce() {
        lifecycle.start()
        lifecycle.destroy()
        lifecycle.destroy()
        timeoutAction!!.invoke()
        assertEquals(listOf("release", "exit"), events)
    }

    @Test(expected = IllegalStateException::class)
    fun attachingToAnEndingHelperFailsSoTheClientBindsANewOne() {
        lifecycle.destroy()
        lifecycle.attach(FakeToken())
    }

    @Test
    fun attachBeforeStartCancelsTheTimeoutAtOnce() {
        lifecycle.attach(FakeToken())
        lifecycle.start()
        assertTrue(timeoutCancelled)
    }

    private class FakeToken(var alive: Boolean = true) : ClientLifecycle.Token {
        var unlinked = false
        var links = 0
        private var onDeath: (() -> Unit)? = null

        override val isAlive: Boolean get() = alive

        override fun linkToDeath(onDeath: () -> Unit): Boolean {
            if (!alive) return false
            links += 1
            this.onDeath = onDeath
            return true
        }

        override fun unlinkToDeath() {
            unlinked = true
            onDeath = null
        }

        fun die() {
            alive = false
            onDeath?.invoke()
        }
    }
}
