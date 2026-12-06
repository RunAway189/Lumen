package dev.odinportal.lumen.core.steam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SteamWebApiTest {
    private val beginAnswer = """{"response":{"client_id":"4718228523496104727","challenge_url":"https://s.team/q/1/4718228523496104727",""" +
        """"request_id":"YWJjZGVmZ2hpams=","interval":5,"allowed_confirmations":[{"confirmation_type":4}],"version":1}}"""

    @Test
    fun beginQrAnswerIsParsed() {
        val challenge = SteamWebApi.parseBeginQr(ok(beginAnswer))

        assertEquals("4718228523496104727", challenge.clientId)
        assertEquals("YWJjZGVmZ2hpams=", challenge.requestId)
        assertEquals("https://s.team/q/1/4718228523496104727", challenge.challengeUrl)
        assertEquals(5_000L, challenge.intervalMillis)
    }

    @Test
    fun beginQrIntervalIsClampedAndDefaulted() {
        val fast = beginAnswer.replace("\"interval\":5", "\"interval\":0.1")
        val missing = beginAnswer.replace("\"interval\":5,", "")

        assertEquals(1_000L, SteamWebApi.parseBeginQr(ok(fast)).intervalMillis)
        assertEquals(5_000L, SteamWebApi.parseBeginQr(ok(missing)).intervalMillis)
    }

    @Test
    fun challengeUrlOffSteamIsRefused() {
        val elsewhere = beginAnswer.replace("https://s.team/q/1/", "https://example.com/q/1/")
        val plain = beginAnswer.replace("https://s.team/q/1/", "http://s.team/q/1/")

        assertThrows(SteamApiException::class.java) { SteamWebApi.parseBeginQr(ok(elsewhere)) }
        assertThrows(SteamApiException::class.java) { SteamWebApi.parseBeginQr(ok(plain)) }
    }

    @Test
    fun beginQrFailureNamesStatusAndEresult() {
        val error = assertThrows(SteamApiException::class.java) {
            SteamWebApi.parseBeginQr(SteamHttpResponse(503, 20, ""))
        }

        assertEquals(503, error.status)
        assertEquals(20, error.eresult)
        assertTrue(error.message!!.contains("HTTP 503 (eresult 20)"))
    }

    @Test
    fun pollWithoutTokensIsWaiting() {
        val result = SteamWebApi.parsePoll(ok("""{"response":{"had_remote_interaction":false}}"""))

        assertTrue(result is PollResult.Waiting)
        assertNull((result as PollResult.Waiting).newChallengeUrl)
    }

    @Test
    fun rotatedChallengeIsReported() {
        val result = SteamWebApi.parsePoll(ok("""{"response":{"new_challenge_url":"https://s.team/q/1/99","had_remote_interaction":false}}"""))

        assertEquals("https://s.team/q/1/99", (result as PollResult.Waiting).newChallengeUrl)
    }

    @Test
    fun approvedPollYieldsTokensAndSteamIdFromTheAccessToken() {
        val access = jwt(exp = 2_000_000_000)
        val refresh = jwt(sub = "76561198000000002")
        val body = """{"response":{"refresh_token":"$refresh","access_token":"$access","had_remote_interaction":true,"account_name":"gaben\u0007"}}"""

        val login = (SteamWebApi.parsePoll(ok(body)) as PollResult.Approved).login

        assertEquals(STEAM_ID, login.steamId)
        assertEquals(refresh, login.refreshToken)
        assertEquals(access, login.accessToken)
        assertEquals("gaben", login.accountName)
        assertFalse(login.toString().contains(refresh))
        assertFalse(login.toString().contains(access))
    }

    @Test
    fun approvedPollWithoutAccessTokenTakesSteamIdFromTheRefreshToken() {
        val refresh = jwt()
        val login = (SteamWebApi.parsePoll(ok("""{"response":{"refresh_token":"$refresh"}}""")) as PollResult.Approved).login

        assertEquals(STEAM_ID, login.steamId)
        assertNull(login.accessToken)
        assertNull(login.accountName)
    }

    @Test
    fun approvedPollWithoutSteamIdFailsLoudly() {
        val error = assertThrows(SteamApiException::class.java) {
            SteamWebApi.parsePoll(ok("""{"response":{"refresh_token":"${jwt(sub = null)}","access_token":"${jwt(sub = "nope")}"}}"""))
        }

        assertTrue(error.message!!.contains("no SteamID"))
    }

    @Test
    fun malformedTokensFailLoudly() {
        assertThrows(SteamApiException::class.java) {
            SteamWebApi.parsePoll(ok("""{"response":{"refresh_token":"not a token"}}"""))
        }
    }

    @Test
    fun expiredSessionIsRecognisedByEresult() {
        assertEquals(PollResult.Expired, SteamWebApi.parsePoll(ok("""{"response":{}}""", eresult = EResult.FILE_NOT_FOUND)))
        assertEquals(PollResult.Expired, SteamWebApi.parsePoll(SteamHttpResponse(400, EResult.EXPIRED, "")))
    }

    @Test
    fun otherPollFailuresThrow() {
        val error = assertThrows(SteamApiException::class.java) { SteamWebApi.parsePoll(SteamHttpResponse(401, null, "")) }

        assertTrue(error.isUnauthorized)
        assertThrows(SteamApiException::class.java) { SteamWebApi.parsePoll(ok("not json")) }
        assertThrows(SteamApiException::class.java) { SteamWebApi.parsePoll(ok("""{"nothing":1}""")) }
    }

    @Test
    fun ownedGamesAreParsedAndValidated() {
        val longName = "x".repeat(500)
        val body = """{"response":{"game_count":6,"games":[
            {"appid":1687950,"name":"Persona 5 Royal","playtime_forever":1234,"rtime_last_played":1700000000},
            {"appid":10,"name":"  Counter-Strike\n ","playtime_forever":0},
            {"appid":-5,"name":"Negative"},
            {"appid":4294967296,"name":"Too big"},
            {"appid":10,"name":"Duplicate"},
            {"appid":20,"name":"$longName"},
            {"appid":30}
        ]}}"""

        val games = SteamWebApi.parseOwnedGames(ok(body))

        assertEquals(listOf(1687950, 10, 20, 30), games.map { it.appId })
        assertEquals(OwnedSteamGame(1687950, "Persona 5 Royal", 1234, 1_700_000_000L), games[0])
        assertEquals("Counter-Strike", games[1].name)
        assertEquals(0L, games[1].lastPlayedEpochSeconds)
        assertEquals(SteamWebApi.MAX_NAME_LENGTH, games[2].name.length)
        assertEquals("Steam app 30", games[3].name)
    }

    @Test
    fun emptyLibraryIsNotAnError() {
        assertEquals(emptyList<OwnedSteamGame>(), SteamWebApi.parseOwnedGames(ok("""{"response":{"game_count":0}}""")))
    }

    @Test
    fun missingGamesListFailsWithStatus() {
        val error = assertThrows(SteamApiException::class.java) { SteamWebApi.parseOwnedGames(ok("""{"response":{}}""")) }

        assertTrue(error.message!!.contains("HTTP 200"))
        val denied = assertThrows(SteamApiException::class.java) { SteamWebApi.parseOwnedGames(SteamHttpResponse(401, 8, "")) }
        assertTrue(denied.isUnauthorized)
        assertTrue(denied.message!!.contains("HTTP 401 (eresult 8)"))
    }

    @Test
    fun ownedGamesUrlCarriesTheTokenOnlyInTheQuery() {
        val url = SteamWebApi.ownedGamesUrl("a.b+c", STEAM_ID)

        assertTrue(url.startsWith("https://api.steampowered.com/IPlayerService/GetOwnedGames/v1/?access_token=a.b%2Bc&steamid=$STEAM_ID"))
        assertTrue(url.endsWith("&include_appinfo=1&include_played_free_games=1"))
    }

    @Test
    fun jwtSubjectAndExpiryAreDecoded() {
        val token = jwt(exp = 1_800_000_000)

        assertEquals(STEAM_ID, SteamJwt.steamId(token))
        assertEquals(1_800_000_000_000L, SteamJwt.expiresAtMillis(token))
    }

    @Test
    fun jwtWithPaddingOrWithoutClaimsIsHandled() {
        val padded = jwt(exp = 1L).split('.').let { (h, p, s) -> "$h.$p==.$s" }

        assertEquals(1_000L, SteamJwt.expiresAtMillis(padded))
        assertNull(SteamJwt.expiresAtMillis(jwt(exp = null)))
        assertNull(SteamJwt.steamId(jwt(sub = "123")))
        assertNull(SteamJwt.claims("abc"))
        assertNull(SteamJwt.claims("a.%%%.c"))
        assertNull(SteamJwt.claims("a.bm90IGpzb24.c"))
    }

    @Test
    fun gameAchievementsAreReadWithIconsAndRarity() {
        val answer = """{"response":{"achievements":[""" +
            """{"internal_name":"TheFool","localized_name":"The Fool","localized_desc":"Become a mercenary.",""" +
            """"icon":"7975d6e5d790b88f030195e3b1a38e49a5de1c8d.jpg","icon_gray":"961e51e8bd9e1ec292687055b6d1a4486b0e124d.jpg","hidden":true,"player_percent_unlocked":"88.5"},""" +
            """{"internal_name":"Odd","localized_name":"","localized_desc":"","icon":"../evil.jpg","player_percent_unlocked":"n/a"}]}}"""
        val list = SteamWebApi.parseGameAchievements(1091500, ok(answer))

        assertEquals(2, list.size)
        val fool = list[0]
        assertEquals("The Fool", fool.name)
        assertTrue(fool.hidden)
        assertEquals(88.5, fool.percent!!, 0.001)
        assertEquals("https://cdn.akamai.steamstatic.com/steamcommunity/public/images/apps/1091500/7975d6e5d790b88f030195e3b1a38e49a5de1c8d.jpg", fool.iconUrl)
        assertEquals("Odd", list[1].name)
        assertNull(list[1].iconUrl)
        assertNull(list[1].percent)
    }

    @Test
    fun unlockedAchievementsAreMatchedByIconOrName() {
        val answer = """{"response":{"games":[{"appid":714010,"total_achievements":114,"achievements":[""" +
            """{"statid":3,"bit":27,"name":"Detection Noob","desc":"Played Detection 1 Time","icon":"1a60e34a94578adf75df4294dcc8c4346b2a34f0.jpg"},""" +
            """{"statid":3,"bit":2,"name":"Strafetrack Pro","icon":"not-a-hash.jpg"}]}]}}"""
        val unlocked = SteamWebApi.parseUnlockedAchievements(714010, ok(answer))
        fun info(name: String, icon: String?) = SteamAchievementInfo(name, name, "", icon, null, false, null)

        assertTrue(unlocked.matches(info("Renamed", "https://cdn.akamai.steamstatic.com/steamcommunity/public/images/apps/714010/1a60e34a94578adf75df4294dcc8c4346b2a34f0.jpg")))
        assertTrue(unlocked.matches(info("Strafetrack Pro", null)))
        assertFalse(unlocked.matches(info("Spidershot Noob", "https://cdn.akamai.steamstatic.com/steamcommunity/public/images/apps/714010/ffff.jpg")))
        assertTrue(SteamWebApi.unlockedAchievementsUrl("tok", "7656", 714010).startsWith("https://api.steampowered.com/IPlayerService/GetTopAchievementsForGames/v1/?access_token=tok"))
    }

    // ---- the player's own Web API key ----

    private val webKey = "ABCDEF0123456789abcdef0123456789"

    @Test
    fun keyedUrlsCarryTheKeyInsteadOfAToken() {
        val owned = SteamWebApi.ownedGamesKeyUrl(webKey, STEAM_ID)
        assertTrue(owned.startsWith("https://api.steampowered.com/IPlayerService/GetOwnedGames/v1/?key=$webKey&steamid=$STEAM_ID"))
        assertFalse(owned.contains("access_token"))
        val player = SteamWebApi.playerAchievementsUrl(webKey, STEAM_ID, 714010)
        assertEquals("https://api.steampowered.com/ISteamUserStats/GetPlayerAchievements/v1/?key=$webKey&steamid=$STEAM_ID&appid=714010&l=english", player)
    }

    @Test
    fun playerAchievementsAreMatchedByApiNameWithTheirTimes() {
        val answer = """{"playerstats":{"steamID":"$STEAM_ID","gameName":"Aim Lab","achievements":[""" +
            """{"apiname":"WON","achieved":1,"unlocktime":1700000000},{"apiname":"LOST","achieved":0,"unlocktime":0},""" +
            """{"apiname":"","achieved":1,"unlocktime":5}],"success":true}}"""
        val unlocked = SteamWebApi.parsePlayerAchievements(ok(answer, eresult = null))
        fun info(apiName: String) = SteamAchievementInfo(apiName, "Shown $apiName", "", null, null, false, null)

        assertTrue(unlocked.matches(info("WON")))
        assertEquals(1_700_000_000L, unlocked.unlockedAt(info("WON")))
        assertFalse(unlocked.matches(info("LOST")))
        assertEquals(0L, unlocked.unlockedAt(info("LOST")))
        assertEquals(1, unlocked.count)
    }

    @Test
    fun aPrivateProfileIsToldApartFromARefusedKey() {
        val private = assertThrows(SteamApiException::class.java) {
            SteamWebApi.parsePlayerAchievements(SteamHttpResponse(403, null, """{"playerstats":{"error":"Profile is not public","success":false}}"""))
        }
        assertEquals(SteamPlayerErrors.PRIVATE_PROFILE, private.message)
        val refused = assertThrows(SteamApiException::class.java) {
            SteamWebApi.parsePlayerAchievements(SteamHttpResponse(403, null, "<html><body>Access is denied. Please verify your key= parameter.</body></html>"))
        }
        assertEquals(SteamPlayerErrors.KEY_REJECTED, refused.message)
        val noStats = assertThrows(SteamApiException::class.java) {
            SteamWebApi.parsePlayerAchievements(SteamHttpResponse(400, null, """{"playerstats":{"error":"Requested app has no stats","success":false}}"""))
        }
        assertEquals("Steam didn't send your achievements: HTTP 400", noStats.message)
    }

    @Test
    fun keyedOwnedGamesTellAPrivateProfileAndARefusedKey() {
        val private = assertThrows(SteamApiException::class.java) { SteamWebApi.parseOwnedGames(ok("""{"response":{}}""", eresult = null), keyed = true) }
        assertEquals(SteamPlayerErrors.PRIVATE_PROFILE, private.message)
        val refused = assertThrows(SteamApiException::class.java) { SteamWebApi.parseOwnedGames(SteamHttpResponse(403, null, "Forbidden"), keyed = true) }
        assertEquals(SteamPlayerErrors.KEY_REJECTED, refused.message)
        assertEquals(emptyList<OwnedSteamGame>(), SteamWebApi.parseOwnedGames(ok("""{"response":{"game_count":0}}"""), keyed = true))
    }

    @Test
    fun theScreensShowTheWholeSentencesAsTheyAreAndLeadIntoOthers() {
        assertEquals(SteamPlayerErrors.PRIVATE_PROFILE, SteamPlayerErrors.line(SteamPlayerErrors.PRIVATE_PROFILE))
        assertEquals(SteamPlayerErrors.SIGN_IN_AGAIN, SteamPlayerErrors.line(SteamPlayerErrors.SIGN_IN_AGAIN))
        assertEquals("Your unlocks couldn't be read: HTTP 500", SteamPlayerErrors.line("HTTP 500"))
    }
}
