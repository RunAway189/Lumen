package dev.odinportal.lumen.privileged

/**
 * Ties the privileged helper's life to Lumen's process (ADR-0003 amendment "helper lifecycle"). Shizuku does not reliably
 * end a `daemon(false)` UserService when its client dies abruptly (install, force-stop, crash), and the next Lumen
 * process binds a new one, so each helper ends itself:
 * - when the attached client dies, after [release] (nothing may stay frozen behind a dead Lumen);
 * - when no client attaches within [attachTimeoutMillis] of [start] (nothing was frozen, nothing to release);
 * - on `destroy()`, releasing first only when no live client remains to do it (a live Lumen keeps its own record and
 *   unfreezes the paused game itself).
 *
 * A later client (a new Lumen process Shizuku handed this helper to) replaces the earlier one; only the death of the
 * current client ends the helper. [exit] runs at most once.
 */
internal class ClientLifecycle(
    private val schedule: (delayMillis: Long, action: () -> Unit) -> Cancel,
    private val release: () -> Unit,
    private val exit: () -> Unit,
    private val attachTimeoutMillis: Long = ATTACH_TIMEOUT_MILLIS,
) {
    /** The client's Binder token as seen in the helper. Implementations must hold the remote binder strongly. */
    interface Token {
        /** Asks the client's process (a transaction), so a client that just died reads as dead. */
        val isAlive: Boolean

        /** False when the client is already dead. */
        fun linkToDeath(onDeath: () -> Unit): Boolean

        fun unlinkToDeath()
    }

    fun interface Cancel {
        fun cancel()
    }

    private val lock = Any()
    private var client: Token? = null
    private var timeout: Cancel? = null
    private var ending = false

    fun start() {
        val scheduled = schedule(attachTimeoutMillis) { onAttachTimeout() }
        val cancelNow = synchronized(lock) {
            if (client != null || ending) {
                true
            } else {
                timeout = scheduled
                false
            }
        }
        if (cancelNow) scheduled.cancel()
    }

    /** Makes [token] the client. Throws when the helper is already ending, so the client binds a new one. */
    fun attach(token: Token) {
        val previous: Token?
        val pendingTimeout: Cancel?
        synchronized(lock) {
            check(!ending) { "the privileged service is shutting down" }
            if (client == token) return
            previous = client
            pendingTimeout = timeout
            client = token
            timeout = null
        }
        pendingTimeout?.cancel()
        previous?.unlinkToDeath()
        if (!token.linkToDeath { onClientDied(token) }) onClientDied(token)
    }

    fun destroy() {
        val current = synchronized(lock) {
            if (ending) return
            ending = true
            client
        }
        if (current?.isAlive != true) release()
        exit()
    }

    private fun onClientDied(token: Token) {
        synchronized(lock) {
            if (ending || client != token) return
            ending = true
        }
        release()
        exit()
    }

    private fun onAttachTimeout() {
        synchronized(lock) {
            if (ending || client != null) return
            ending = true
        }
        exit()
    }

    companion object {
        /** Lumen attaches within a few hundred ms of the bind (its handshake is bounded at 3 s). */
        const val ATTACH_TIMEOUT_MILLIS = 20_000L
    }
}
