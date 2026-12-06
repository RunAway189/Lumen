package dev.odinportal.lumen.privileged

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

internal fun daemonThreads(name: String): ThreadFactory = ThreadFactory { runnable ->
    Thread(runnable, name).apply { isDaemon = true }
}

/**
 * Runs blocking binder calls on one dedicated thread with a deadline. A binder transact cannot be
 * cancelled, so a call that overruns keeps the thread; until it returns, later calls fail fast with
 * [PrivilegedFailure.StillHung] instead of queueing behind it. Calls are serialised.
 */
internal class BoundedCaller(threadName: String, private val timeoutMillis: Long) {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor(daemonThreads(threadName))
    private val lock = Any()
    private var overrunCall: Future<*>? = null

    fun <T> call(block: () -> T): T = synchronized(lock) {
        val previous = overrunCall
        if (previous != null) {
            if (!previous.isDone) throw PrivilegedFailure.StillHung()
            overrunCall = null
        }
        val future = executor.submit(Callable(block))
        try {
            future.get(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (timeout: TimeoutException) {
            overrunCall = future
            throw PrivilegedFailure.TimedOut(timeoutMillis)
        } catch (failure: ExecutionException) {
            val cause = failure.cause ?: failure
            throw cause as? PrivilegedFailure ?: PrivilegedFailure.Remote(cause)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw PrivilegedFailure.Remote(interrupted)
        }
    }
}
