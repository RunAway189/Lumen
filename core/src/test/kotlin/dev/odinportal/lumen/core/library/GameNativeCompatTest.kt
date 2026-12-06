package dev.odinportal.lumen.core.library

import dev.odinportal.lumen.core.metadata.MetadataHttp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/** GameNative's public compatibility list (`gamenative-compat/data/worklist.json`): parsing, keys, labels and the cache. */
@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class GameNativeCompatTest {
    @get:Rule
    val tmp = TemporaryFolder()

    /** The shape of the real file (2026-12-05), trimmed to the fields that matter plus a few that don't. */
    private val sample = """
        {
          "generated_at": "2026-12-05T04:15:11.878Z",
          "window": { "ratings_since": "2026-09-06T04:15:11.878Z", "gpu": "Adreno + Turnip" },
          "rules": { "broken": "20+ ratings" },
          "counts": { "BROKEN": 1, "WORKS": 2 },
          "games": [
            { "game_id": 106, "name": "Ok Game", "store": "STEAM", "app_id": "STEAM_250900", "ratings": 3113, "verdict": "WORKS", "fixed_at": null, "telemetry": { "users": 5 } },
            { "game_id": 2, "name": "Broken Game", "store": "STEAM", "app_id": "STEAM_10", "ratings": 40, "verdict": "BROKEN" },
            { "game_id": 3, "name": "Rough Start", "store": "STEAM", "app_id": "STEAM_11", "ratings": 30, "verdict": "FIRST_RUN_FRICTION" },
            { "game_id": 4, "name": "Same Game Twice", "store": "STEAM", "app_id": "STEAM_12", "ratings": 25, "verdict": "BROKEN" },
            { "game_id": 5, "name": "Same Game Twice", "store": "STEAM", "app_id": "STEAM_12", "ratings": 90, "verdict": "MIXED" },
            { "game_id": 6, "name": "No Id", "store": "STEAM", "app_id": null, "ratings": 50, "verdict": "WORKS" },
            { "game_id": 7, "name": "Epic Row Id", "store": "EPIC", "app_id": "EPIC_4", "ratings": 50, "verdict": "WORKS" },
            { "game_id": 8, "name": "A GOG Game", "store": "GOG", "app_id": "GOG_1458058109", "ratings": 21, "verdict": "LIKELY_BROKEN" },
            { "game_id": 9, "name": "New Verdict", "store": "STEAM", "app_id": "STEAM_13", "ratings": 50, "verdict": "SOMETHING_NEW" },
            { "game_id": 10, "name": "Fixed", "store": "STEAM", "app_id": "STEAM_14", "ratings": 50, "verdict": "FIX_PENDING" }
          ]
        }
    """.trimIndent()

    private fun parse(json: String = sample) = GameNativeCompatList.parse(json.reader())

    @Test
    fun parsesVerdictsBySharedStoreId() {
        val verdicts = parse()
        assertEquals(
            mapOf(
                "STEAM_250900" to GameNativeVerdict.WORKS,
                "STEAM_10" to GameNativeVerdict.BROKEN,
                "STEAM_11" to GameNativeVerdict.FIRST_RUN_FRICTION,
                "STEAM_12" to GameNativeVerdict.MIXED,
                "GOG_1458058109" to GameNativeVerdict.LIKELY_BROKEN,
                "STEAM_14" to GameNativeVerdict.FIX_PENDING,
            ),
            verdicts,
        )
    }

    @Test
    fun aGameListedTwiceKeepsTheVerdictWithMoreRatings() {
        assertEquals(GameNativeVerdict.MIXED, parse()["STEAM_12"])
    }

    @Test
    fun unknownVerdictsMissingIdsAndEpicRowIdsAreSkipped() {
        val verdicts = parse()
        assertNull(verdicts["STEAM_13"])
        assertNull(verdicts["EPIC_4"])
        assertTrue(verdicts.keys.none { it.isBlank() })
    }

    @Test
    fun anEmptyOrOddListGivesNothing() {
        assertTrue(parse("""{"generated_at":"x"}""").isEmpty())
        assertTrue(parse("""{"games":[]}""").isEmpty())
        assertTrue(parse("""{"games":{"oops":1}}""").isEmpty())
    }

    @Test
    fun keysForGameNativeSteamAndGogGamesOnly() {
        assertEquals("STEAM_250900", GameNativeCompatList.keyFor("gamenative:STEAM:250900"))
        assertEquals("GOG_1458058109", GameNativeCompatList.keyFor("gamenative:GOG:1458058109"))
        assertNull(GameNativeCompatList.keyFor("gamenative:EPIC:4"))
        assertNull(GameNativeCompatList.keyFor("gamenative:AMAZON:3"))
        assertNull(GameNativeCompatList.keyFor("gamenative:CUSTOM_GAME:250900"))
        assertNull(GameNativeCompatList.keyFor("gamenative:STEAM:0"))
        assertNull(GameNativeCompatList.keyFor("android:com.example.game"))
        assertNull(GameNativeCompatList.keyFor("droiddeck:STEAM:250900"))
        assertNull(GameNativeCompatList.keyFor("moonlight:host:250900"))
    }

    @Test
    fun verdictForLooksUpOnlyGameNativeGames() {
        val verdicts = parse()
        assertEquals(GameNativeVerdict.WORKS, verdicts.verdictFor("gamenative:STEAM:250900"))
        assertNull(verdicts.verdictFor("droiddeck:STEAM:250900"))
        assertNull(verdicts.verdictFor("gamenative:STEAM:999"))
    }

    @Test
    fun labelsAndTones() {
        val expected = mapOf(
            GameNativeVerdict.WORKS to ("Plays well" to CompatTone.GOOD),
            GameNativeVerdict.FIRST_RUN_FRICTION to ("Playable" to CompatTone.FAIR),
            GameNativeVerdict.MIXED to ("Mixed" to CompatTone.FAIR),
            GameNativeVerdict.FIX_PENDING to ("Fix pending" to CompatTone.NEUTRAL),
            GameNativeVerdict.LIKELY_BROKEN to ("Likely broken" to CompatTone.BAD),
            GameNativeVerdict.BROKEN to ("Broken" to CompatTone.BAD),
        )
        assertEquals(GameNativeVerdict.entries.toSet(), expected.keys)
        expected.forEach { (verdict, labelTone) -> assertEquals(labelTone, verdict.label to verdict.tone) }
    }

    @Test
    fun theCacheFileRoundTrips() {
        val verdicts = parse()
        assertEquals(1234L to verdicts, GameNativeCompatList.decode(GameNativeCompatList.encode(1234L, verdicts)))
        assertNull(GameNativeCompatList.decode(""))
        assertNull(GameNativeCompatList.decode("garbage"))
    }

    private class CountingHttp(var answer: () -> String) : MetadataHttp {
        val urls = mutableListOf<String>()
        override suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray {
            urls += url
            return answer().toByteArray()
        }
        override suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): ByteArray =
            error("no POST")
    }

    @Test
    fun readsTheListAtMostOnceADayAndKeepsItOnDisk() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        var now = 30L * 24 * 60 * 60_000L
        val http = CountingHttp { sample }
        val folder = tmp.newFolder("compat")
        val catalog = GameNativeCompatCatalog(scope, http, folder, clock = { now }, io = dispatcher)
        catalog.refresh()
        scope.advanceUntilIdle()
        assertEquals(listOf(GameNativeCompatList.URL), http.urls)
        assertEquals(GameNativeVerdict.WORKS, catalog.verdicts.value["STEAM_250900"])

        now += GameNativeCompatCatalog.FRESH_MILLIS - 1
        catalog.refresh()
        scope.advanceUntilIdle()
        assertEquals(1, http.urls.size)

        // a new run shows the list from disk at once and doesn't read it again while it's fresh
        val offline = CountingHttp { throw IOException("offline") }
        val again = GameNativeCompatCatalog(scope, offline, folder, clock = { now }, io = dispatcher)
        again.refresh()
        scope.advanceUntilIdle()
        assertTrue(offline.urls.isEmpty())
        assertEquals(GameNativeVerdict.BROKEN, again.verdicts.value["STEAM_10"])

        now += 2
        catalog.refresh()
        scope.advanceUntilIdle()
        assertEquals(2, http.urls.size)
    }

    @Test
    fun aFailedReadKeepsWhatWasShownAndWaitsBeforeTryingAgain() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        var now = 30L * 24 * 60 * 60_000L
        val folder = tmp.newFolder("compat")
        folder.resolve("verdicts.tsv").writeText(GameNativeCompatList.encode(0L, mapOf("STEAM_10" to GameNativeVerdict.BROKEN)))
        val http = CountingHttp { throw IOException("offline") }
        val catalog = GameNativeCompatCatalog(scope, http, folder, clock = { now }, io = dispatcher)
        catalog.refresh()
        scope.advanceUntilIdle()
        assertEquals(1, http.urls.size)
        assertEquals(GameNativeVerdict.BROKEN, catalog.verdicts.value["STEAM_10"])

        now += GameNativeCompatCatalog.RETRY_MILLIS - 1
        catalog.refresh()
        scope.advanceUntilIdle()
        assertEquals(1, http.urls.size)

        now += 1
        http.answer = { sample }
        catalog.refresh()
        scope.advanceUntilIdle()
        assertEquals(2, http.urls.size)
        assertEquals(GameNativeVerdict.WORKS, catalog.verdicts.value["STEAM_250900"])
    }
}
