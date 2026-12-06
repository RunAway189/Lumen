package dev.odinportal.lumen.core.library

import android.util.JsonReader
import android.util.JsonToken
import dev.odinportal.lumen.core.diagnostics.LumenLog
import dev.odinportal.lumen.core.metadata.MetadataHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.Reader

/** How a game's verdict reads: good, fair, bad, or a neutral state. */
enum class CompatTone { GOOD, FAIR, BAD, NEUTRAL }

/**
 * The verdicts of GameNative's public compatibility list (`GameNative/gamenative-compat`, `data/worklist.json`), built
 * nightly from players' ratings in GameNative and its render telemetry on Adreno + Turnip. A game needs 20 ratings to be
 * listed; anything else is unknown and shows nothing.
 */
enum class GameNativeVerdict(val label: String, val tone: CompatTone) {
    WORKS("Plays well", CompatTone.GOOD),
    FIRST_RUN_FRICTION("Playable", CompatTone.FAIR),
    MIXED("Mixed", CompatTone.FAIR),
    FIX_PENDING("Fix pending", CompatTone.NEUTRAL),
    LIKELY_BROKEN("Likely broken", CompatTone.BAD),
    BROKEN("Broken", CompatTone.BAD),
}

/** GameNative compatibility verdicts by list key ([GameNativeCompatList.keyFor]); [refresh] reads the list when it's due. */
interface GameNativeCompatibility {
    val verdicts: StateFlow<Map<String, GameNativeVerdict>>
    fun refresh()
}

object NoGameNativeCompatibility : GameNativeCompatibility {
    override val verdicts: StateFlow<Map<String, GameNativeVerdict>> = MutableStateFlow(emptyMap())
    override fun refresh() = Unit
}

/** The verdict of a game, null when it isn't a GameNative game the list knows. */
fun Map<String, GameNativeVerdict>.verdictFor(gameId: String): GameNativeVerdict? =
    GameNativeCompatList.keyFor(gameId)?.let(::get)

object GameNativeCompatList {
    const val HOST = "raw.githubusercontent.com"
    const val URL = "https://$HOST/GameNative/gamenative-compat/main/data/worklist.json"
    const val PAGE = "https://github.com/GameNative/gamenative-compat"
    const val MAX_BYTES = 12 * 1024 * 1024

    /** Only store ids every player shares: GameNative's Epic and Amazon ids are rows of its own database. */
    private val SHARED_ID_STORES = setOf("STEAM", "GOG")

    /** `gamenative:STEAM:250900` is listed as `STEAM_250900`; null for other games and other stores. */
    fun keyFor(gameId: String): String? {
        val parts = gameId.split(':')
        if (parts.size != 3 || parts[0] != "gamenative" || parts[1] !in SHARED_ID_STORES) return null
        val id = parts[2].toLongOrNull()?.takeIf { it > 0 } ?: return null
        return "${parts[1]}_$id"
    }

    /**
     * Reads `games[].app_id`, `verdict` and `ratings`, streamed (the list is a few MB). Unknown verdicts and games without
     * an id are skipped; when a key is listed twice the entry with more ratings wins.
     */
    fun parse(reader: Reader): Map<String, GameNativeVerdict> {
        val best = HashMap<String, Pair<GameNativeVerdict, Int>>()
        JsonReader(reader).use { json ->
            json.beginObject()
            while (json.hasNext()) {
                if (json.nextName() != "games" || json.peek() != JsonToken.BEGIN_ARRAY) {
                    json.skipValue()
                    continue
                }
                json.beginArray()
                while (json.hasNext()) {
                    var key: String? = null
                    var verdict: GameNativeVerdict? = null
                    var ratings = 0
                    json.beginObject()
                    while (json.hasNext()) {
                        val name = json.nextName()
                        when {
                            json.peek() == JsonToken.NULL -> json.skipValue()
                            name == "app_id" && json.peek() == JsonToken.STRING -> key = json.nextString()
                            name == "verdict" && json.peek() == JsonToken.STRING -> {
                                val text = json.nextString()
                                verdict = GameNativeVerdict.entries.firstOrNull { it.name == text }
                            }
                            name == "ratings" && json.peek() == JsonToken.NUMBER -> ratings = json.nextInt()
                            else -> json.skipValue()
                        }
                    }
                    json.endObject()
                    val store = key?.substringBefore('_')
                    if (key != null && verdict != null && store in SHARED_ID_STORES) {
                        val seen = best[key]
                        if (seen == null || ratings > seen.second) best[key] = verdict to ratings
                    }
                }
                json.endArray()
            }
            json.endObject()
        }
        return best.mapValues { it.value.first }
    }

    /** The cache file: `fetched <millis>` then one `KEY<TAB>VERDICT` a line. */
    fun encode(fetchedAt: Long, verdicts: Map<String, GameNativeVerdict>): String = buildString {
        append("fetched ").append(fetchedAt).append('\n')
        verdicts.forEach { (key, verdict) -> append(key).append('\t').append(verdict.name).append('\n') }
    }

    fun decode(text: String): Pair<Long, Map<String, GameNativeVerdict>>? {
        val lines = text.lineSequence().iterator()
        if (!lines.hasNext()) return null
        val fetchedAt = lines.next().removePrefix("fetched ").trim().toLongOrNull() ?: return null
        val verdicts = HashMap<String, GameNativeVerdict>()
        lines.forEach { line ->
            val key = line.substringBefore('\t', "")
            val verdict = GameNativeVerdict.entries.firstOrNull { it.name == line.substringAfter('\t', "") }
            if (key.isNotEmpty() && verdict != null) verdicts[key] = verdict
        }
        return fetchedAt to verdicts
    }
}

/**
 * GameNative's compatibility list, read at most once a day while a GameNative game's info is on screen (never in the
 * background or during a game), kept in [folder] so it shows offline. A failed read waits 30 minutes before the next try.
 */
class GameNativeCompatCatalog(
    private val scope: CoroutineScope,
    private val http: MetadataHttp,
    private val folder: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : GameNativeCompatibility {
    private val file = File(folder, "verdicts.tsv")
    private val mutableVerdicts = MutableStateFlow<Map<String, GameNativeVerdict>>(emptyMap())
    override val verdicts: StateFlow<Map<String, GameNativeVerdict>> = mutableVerdicts
    private var loaded = false
    private var fetchedAt = 0L
    private var failedAt = 0L
    private var job: Job? = null

    override fun refresh() {
        if (job?.isActive == true) return
        if (loaded && !due()) return
        job = scope.launch {
            if (!loaded) {
                withContext(io) { runCatching { GameNativeCompatList.decode(file.readText()) }.getOrNull() }?.let { (at, cached) ->
                    fetchedAt = at
                    mutableVerdicts.value = cached
                }
                loaded = true
            }
            if (!due()) return@launch
            try {
                val list = withContext(io) {
                    val bytes = http.get(GameNativeCompatList.URL, emptyMap(), GameNativeCompatList.MAX_BYTES)
                    GameNativeCompatList.parse(bytes.inputStream().reader(Charsets.UTF_8))
                }
                fetchedAt = clock()
                mutableVerdicts.value = list
                withContext(io) {
                    runCatching {
                        folder.mkdirs()
                        file.writeText(GameNativeCompatList.encode(fetchedAt, list))
                    }.onFailure { LumenLog.w(TAG, "Compatibility list not saved", it.message) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failedAt = clock()
                LumenLog.w(TAG, "Compatibility list failed", e.message)
            }
        }
    }

    private fun due(): Boolean {
        val now = clock()
        return now - fetchedAt >= FRESH_MILLIS && now - failedAt >= RETRY_MILLIS
    }

    companion object {
        private const val TAG = "LumenGnCompat"
        const val FRESH_MILLIS = 24 * 60 * 60_000L
        const val RETRY_MILLIS = 30 * 60_000L
    }
}
