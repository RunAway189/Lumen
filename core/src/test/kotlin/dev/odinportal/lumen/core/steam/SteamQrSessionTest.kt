package dev.odinportal.lumen.core.steam

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SteamQrSessionTest {
    private val http = FakeSteamHttp()
    private val slept = mutableListOf<Long>()
    private val approved = mutableListOf<SteamLogin>()

    private fun begin(id: Int, interval: Int = 5) = ok(
        """{"response":{"client_id":"$id","challenge_url":"https://s.team/q/1/$id","request_id":"cmVx$id","interval":$interval}}""",
    )

    private val waiting = ok("""{"response":{"had_remote_interaction":false}}""")
    private val expired = ok("""{"response":{}}""", eresult = EResult.FILE_NOT_FOUND)
    private fun approvedAnswer() = ok("""{"response":{"refresh_token":"${jwt()}","access_token":"${jwt()}","account_name":"gaben"}}""")

    private fun session(maxRestarts: Int = 3, onApproved: suspend (SteamLogin) -> Unit = { approved += it }) =
        SteamQrSession(SteamClient(http), "Lumen (test)", onApproved, sleep = { slept += it }, maxRestarts = maxRestarts)

    @Test
    fun showsTheCodeThenApprovesPollingEverySecond() = runBlocking {
        http.on(SteamWebApi.BEGIN_QR_URL, { begin(1, interval = 5) })
        http.on(SteamWebApi.POLL_URL, { waiting }, { waiting }, { approvedAnswer() })

        val states = session().states().toList()

        assertEquals(listOf(SteamQrState.ShowingQr("https://s.team/q/1/1"), SteamQrState.Approved), states)
        assertEquals(listOf(1_000L, 1_000L, 1_000L), slept)
        assertEquals("gaben", approved.single().accountName)
        assertEquals(STEAM_ID, approved.single().steamId)
        val begin = http.callsTo(SteamWebApi.BEGIN_QR_URL).single().fields!!
        assertEquals("Lumen (test)", begin["device_friendly_name"])
        assertEquals("2", begin["platform_type"])
        assertEquals(mapOf("client_id" to "1", "request_id" to "cmVx1"), http.callsTo(SteamWebApi.POLL_URL).first().fields)
    }

    @Test
    fun scanOnThePhoneIsReportedBeforeTheApproval() = runBlocking {
        http.on(SteamWebApi.BEGIN_QR_URL, { begin(1) })
        val scanned = ok("""{"response":{"had_remote_interaction":true}}""")
        http.on(SteamWebApi.POLL_URL, { waiting }, { scanned }, { scanned }, { approvedAnswer() })

        val states = session().states().toList()

        assertEquals(listOf(SteamQrState.ShowingQr("https://s.team/q/1/1"), SteamQrState.Scanned, SteamQrState.Approved), states)
    }

    @Test
    fun rotatedCodeIsShown() = runBlocking {
        http.on(SteamWebApi.BEGIN_QR_URL, { begin(1) })
        http.on(
            SteamWebApi.POLL_URL,
            { ok("""{"response":{"new_challenge_url":"https://s.team/q/1/2"}}""") },
            { ok("""{"response":{"new_challenge_url":"https://s.team/q/1/2"}}""") },
            { approvedAnswer() },
        )

        val states = session().states().toList()

        assertEquals(
            listOf(SteamQrState.ShowingQr("https://s.team/q/1/1"), SteamQrState.ShowingQr("https://s.team/q/1/2"), SteamQrState.Approved),
            states,
        )
    }

    @Test
    fun expiredSessionRestartsWithANewCode() = runBlocking {
        http.on(SteamWebApi.BEGIN_QR_URL, { begin(1) }, { begin(2) })
        http.on(SteamWebApi.POLL_URL, { waiting }, { expired }, { approvedAnswer() })

        val states = session().states().toList()

        assertEquals(
            listOf(
                SteamQrState.ShowingQr("https://s.team/q/1/1"),
                SteamQrState.Expired,
                SteamQrState.ShowingQr("https://s.team/q/1/2"),
                SteamQrState.Approved,
            ),
            states,
        )
        assertEquals(mapOf("client_id" to "2", "request_id" to "cmVx2"), http.callsTo(SteamWebApi.POLL_URL).last().fields)
    }

    @Test
    fun stopsOnExpiredAfterTheRestartLimit() = runBlocking {
        http.on(SteamWebApi.BEGIN_QR_URL, { begin(1) }, { begin(2) })
        http.on(SteamWebApi.POLL_URL, { expired })

        val states = session(maxRestarts = 1).states().toList()

        assertEquals(
            listOf(SteamQrState.ShowingQr("https://s.team/q/1/1"), SteamQrState.Expired, SteamQrState.ShowingQr("https://s.team/q/1/2"), SteamQrState.Expired),
            states,
        )
    }

    @Test
    fun beginFailureIsAnErrorWithTheStatus() = runBlocking {
        http.on(SteamWebApi.BEGIN_QR_URL, { SteamHttpResponse(429, 84, "") })

        val states = session().states().toList()

        val error = states.single() as SteamQrState.Error
        assertTrue(error.message, error.message.contains("HTTP 429 (eresult 84)"))
    }

    @Test
    fun pollRefusalIsAnError() = runBlocking {
        http.on(SteamWebApi.BEGIN_QR_URL, { begin(1) })
        http.on(SteamWebApi.POLL_URL, { SteamHttpResponse(500, 2, "") })

        val states = session().states().toList()

        assertTrue((states.last() as SteamQrState.Error).message.contains("HTTP 500 (eresult 2)"))
    }

    @Test
    fun shortNetworkDropsAreRetriedButLongOnesFail() = runBlocking {
        http.on(SteamWebApi.BEGIN_QR_URL, { begin(1) })
        http.on(SteamWebApi.POLL_URL, { networkDown() }, { networkDown() }, { approvedAnswer() })
        assertEquals(SteamQrState.Approved, session().states().toList().last())

        val offline = FakeSteamHttp()
        offline.on(SteamWebApi.BEGIN_QR_URL, { begin(1) })
        offline.on(SteamWebApi.POLL_URL, { networkDown() })
        val states = SteamQrSession(SteamClient(offline), "Lumen", {}, sleep = {}).states().toList()
        assertEquals(SteamQrSession.MAX_NETWORK_FAILURES, offline.callsTo(SteamWebApi.POLL_URL).size)
        assertTrue((states.last() as SteamQrState.Error).message.startsWith("Can't reach Steam"))
    }

    @Test
    fun failingToSaveTheLoginIsAnError() = runBlocking {
        http.on(SteamWebApi.BEGIN_QR_URL, { begin(1) })
        http.on(SteamWebApi.POLL_URL, { approvedAnswer() })

        val states = session(onApproved = { throw IOException("disk full") }).states().toList()

        assertEquals("Steam approved the sign-in, but Lumen couldn't save it: disk full", (states.last() as SteamQrState.Error).message)
    }

    @Test
    fun sessionWithoutAnswerExpiresOnItsOwn() = runBlocking {
        http.on(SteamWebApi.BEGIN_QR_URL, { begin(1, interval = 30) })
        http.on(SteamWebApi.POLL_URL, { waiting })

        val states = SteamQrSession(SteamClient(http), "Lumen", {}, sleep = { slept += it }, maxRestarts = 0, maxSessionMillis = 90_000).states().toList()

        assertEquals(listOf(SteamQrState.ShowingQr("https://s.team/q/1/1"), SteamQrState.Expired), states)
        assertEquals(90, http.callsTo(SteamWebApi.POLL_URL).size)
    }
}
