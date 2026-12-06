package dev.odinportal.lumen.privileged

sealed class PrivilegedFailure(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Unavailable(reason: String) : PrivilegedFailure(reason)

    class TimedOut(val timeoutMillis: Long) : PrivilegedFailure("privileged call exceeded $timeoutMillis ms")

    class StillHung : PrivilegedFailure("an earlier privileged call has not returned yet")

    class Remote(cause: Throwable) :
        PrivilegedFailure("privileged call failed: ${cause::class.java.simpleName}: ${cause.message}", cause)

    class InvalidReply(detail: String) : PrivilegedFailure("invalid privileged reply: $detail")
}
