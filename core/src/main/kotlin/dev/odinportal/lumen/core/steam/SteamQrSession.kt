package dev.odinportal.lumen.core.steam

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import java.io.IOException

sealed interface SteamQrState {
    data object Idle : SteamQrState

    /** [challengeUrl] is what the QR code encodes; Steam may rotate it while the code is shown. */
    data class ShowingQr(val challengeUrl: String) : SteamQrState

    /** The phone scanned the code; Steam is asking the player to approve the sign-in there. */
    data object Scanned : SteamQrState
    data object Approved : SteamQrState
    data class Error(val message: String) : SteamQrState

    /** Steam let the code expire. A new one follows unless the session already restarted [SteamQrSession.maxRestarts] times. */
    data object Expired : SteamQrState
}

/**
 * Steam's QR sign-in as a cold flow: begin a session, show its code, poll every [POLL_MILLIS] (or Steam's interval when
 * it asks for less) so an approval shows at once, and hand the approved login to [onApproved] before reporting
 * [SteamQrState.Approved]. A scan on the phone is reported as [SteamQrState.Scanned]. An expired code is replaced up to [maxRestarts]
 * times; after that the flow ends on [SteamQrState.Expired]. Collection stops the polling.
 */
class SteamQrSession(
    private val client: SteamClient,
    private val deviceName: String,
    private val onApproved: suspend (SteamLogin) -> Unit,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    val maxRestarts: Int = MAX_RESTARTS,
    private val maxSessionMillis: Long = MAX_SESSION_MILLIS,
) {
    private sealed interface Outcome {
        class Approved(val login: SteamLogin) : Outcome
        data object Expired : Outcome
        class Failed(val message: String) : Outcome
    }

    fun states(): Flow<SteamQrState> = flow {
        var restarts = 0
        while (true) {
            val challenge = try {
                client.beginQr(deviceName)
            } catch (e: IOException) {
                emit(SteamQrState.Error(messageOf(e)))
                return@flow
            }
            emit(SteamQrState.ShowingQr(challenge.challengeUrl))
            when (val outcome = pollUntilDone(challenge)) {
                is Outcome.Failed -> {
                    emit(SteamQrState.Error(outcome.message))
                    return@flow
                }
                is Outcome.Approved -> {
                    val failure = try {
                        onApproved(outcome.login)
                        null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        "Steam approved the sign-in, but Lumen couldn't save it: ${e.message ?: e.javaClass.simpleName}"
                    }
                    emit(if (failure == null) SteamQrState.Approved else SteamQrState.Error(failure))
                    return@flow
                }
                Outcome.Expired -> {
                    emit(SteamQrState.Expired)
                    if (restarts >= maxRestarts) return@flow
                    restarts++
                }
            }
        }
    }

    private suspend fun FlowCollector<SteamQrState>.pollUntilDone(challenge: QrChallenge): Outcome {
        var shownUrl = challenge.challengeUrl
        var scanned = false
        val every = minOf(challenge.intervalMillis, POLL_MILLIS)
        var waited = 0L
        var networkFailures = 0
        while (waited < maxSessionMillis) {
            sleep(every)
            waited += every
            val result = try {
                client.poll(challenge)
            } catch (e: SteamApiException) {
                return Outcome.Failed(messageOf(e))
            } catch (e: IOException) {
                networkFailures++
                if (networkFailures >= MAX_NETWORK_FAILURES) return Outcome.Failed(messageOf(e))
                continue
            }
            networkFailures = 0
            when (result) {
                is PollResult.Waiting -> {
                    if (result.scanned && !scanned) {
                        scanned = true
                        emit(SteamQrState.Scanned)
                        continue
                    }
                    val rotated = result.newChallengeUrl
                    if (!scanned && rotated != null && rotated != shownUrl) {
                        shownUrl = rotated
                        emit(SteamQrState.ShowingQr(rotated))
                    }
                }
                is PollResult.Approved -> return Outcome.Approved(result.login)
                PollResult.Expired -> return Outcome.Expired
            }
        }
        return Outcome.Expired
    }

    private fun messageOf(e: IOException): String = when (e) {
        is SteamApiException -> e.message ?: "Steam refused the sign-in"
        else -> "Can't reach Steam. Check the connection. (${e.message ?: e.javaClass.simpleName})"
    }

    companion object {
        /** Steam asks for 5 s between polls but answers every second (checked); a second makes approval feel instant. */
        const val POLL_MILLIS = 1_000L
        const val MAX_RESTARTS = 3
        const val MAX_NETWORK_FAILURES = 3
        const val MAX_SESSION_MILLIS = 10L * 60 * 1000
    }
}
