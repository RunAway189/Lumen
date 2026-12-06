package dev.odinportal.lumen.core.metadata

import android.util.Log
import kotlinx.coroutines.CancellationException
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** English library art file names from Steam's app info, 2x first; each is relative to `steam/apps/<appid>/`. */
data class SteamLibraryArt(val capsule: List<String>, val hero: List<String>, val logo: List<String>) {
    companion object {
        val NONE = SteamLibraryArt(emptyList(), emptyList(), emptyList())
    }
}

/**
 * Steam's app info (PICS) through `api.steamcmd.net`, an unofficial third-party mirror the user approved (D-6; Selene's
 * `LogoNamesFromAppInfo`). It names the hashed folders of newer games' library art (BALL x PIT's logo), which the store
 * APIs never list. Only a fallback: asked when the store's candidates gave no picture.
 */
object SteamAppInfo {
    const val HOST = "api.steamcmd.net"

    /** A plain file name, optionally in a 40-hex-digit folder; anything else from the mirror is ignored. */
    private val SAFE_NAME = Regex("""^(?:[0-9a-f]{40}/)?[A-Za-z0-9_.-]{1,80}\.(?:png|jpg|jpeg)$""")

    fun infoUrl(appId: Int) = "https://$HOST/v1/info/$appId"

    /** Null when the mirror doesn't know the app; [SteamLibraryArt.NONE] fields when it lists no such art. */
    fun parse(appId: Int, json: String): SteamLibraryArt? {
        val app = JSONObject(json).optJSONObject("data")?.optJSONObject(appId.toString()) ?: return null
        val assets = app.optJSONObject("common")?.optJSONObject("library_assets_full") ?: return null
        fun files(key: String): List<String> = listOf("image2x", "image")
            .mapNotNull { size -> assets.optJSONObject(key)?.optJSONObject(size)?.optStringOrNull("english") }
            .filter { SAFE_NAME.matches(it) && ".." !in it }
            .distinct()
        return SteamLibraryArt(capsule = files("library_capsule"), hero = files("library_hero"), logo = files("library_logo"))
    }

    fun urls(appId: Int, files: List<String>): List<String> = files.map { SteamStore.assetUrl(appId, null, it) }
}

/**
 * [SteamAppInfo] with a short cache. It never fails an ingest: a miss, an error status, a timeout or a changed JSON shape
 * is "no art" for [CACHE_MS], and a transient failure (rate limit, 5xx, network) stops every lookup for [BACKOFF_MS].
 */
internal class SteamAppInfoSource(private val http: MetadataHttp, private val clock: () -> Long) {
    private val cache = TimedCache<Int, SteamLibraryArt>(CACHE_SIZE, CACHE_MS, clock)

    @Volatile private var pausedUntil = 0L

    suspend fun art(appId: Int): SteamLibraryArt? {
        cache[appId]?.let { return it.takeIf { art -> art != SteamLibraryArt.NONE } }
        if (clock() < pausedUntil) return null
        val art = try {
            SteamAppInfo.parse(appId, String(http.get(SteamAppInfo.infoUrl(appId)), Charsets.UTF_8)) ?: SteamLibraryArt.NONE
        } catch (e: CancellationException) {
            throw e
        } catch (_: HttpNotFoundException) {
            SteamLibraryArt.NONE
        } catch (e: IOException) {
            // a rate limit, 5xx, other 4xx or network failure is the same for every app: pause them all
            pausedUntil = clock() + BACKOFF_MS
            Log.i(TAG, "Steam app info unavailable: ${e.message}")
            return null
        } catch (e: JSONException) {
            Log.i(TAG, "Steam app info for $appId unreadable: ${e.message}")
            SteamLibraryArt.NONE
        }
        cache[appId] = art
        return art.takeIf { it != SteamLibraryArt.NONE }
    }

    companion object {
        const val CACHE_MS = 60L * 60 * 1000
        const val BACKOFF_MS = 15L * 60 * 1000
        private const val CACHE_SIZE = 64
        private const val TAG = "LumenMetadata"
    }
}
