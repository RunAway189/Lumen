package dev.odinportal.lumen.core.store

import dev.odinportal.lumen.core.diagnostics.LumenLog
import dev.odinportal.lumen.core.metadata.MetadataHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** The Store's lists as they stand: what came in, when, whether from the offline copy, and whether more are coming. */
data class StoreState(
    val lists: Map<String, List<StoreItem>> = emptyMap(),
    val loadedAt: Long = 0L,
    val fromDisk: Boolean = false,
    val busy: Boolean = false,
    val country: String = "US",
) {
    fun list(key: String): List<StoreItem> = lists[key].orEmpty()
}

/**
 * Selene's StoreData: loads (or refreshes after 30 minutes) every list, each arriving on its own; pages a list further as
 * you scroll; keeps the last good copy on disk so the Store shows something offline. The country (the prices' currency)
 * is the one picked in the Store, else the device's.
 */
class StoreCatalog(
    private val scope: CoroutineScope,
    private val http: MetadataHttp,
    private val folder: File,
    private val owned: () -> StoreOwned,
    private val deviceCountry: () -> String = { Locale.getDefault().country.ifEmpty { "US" } },
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val cacheFile = File(folder, "store-cache.json")
    private val regionFile = File(folder, "store-region.txt")
    private val mutableState = MutableStateFlow(StoreState(country = deviceCountry()))
    val state: StateFlow<StoreState> = mutableState

    private var feeds: StoreFeeds? = null
    private var loadJob: Job? = null
    private val nextPage = HashMap<String, Int>()
    private val paging = HashSet<String>()
    private val exhausted = HashSet<String>()
    private val details = HashMap<String, StoreDetails?>()
    private var chosen: String? = null
    private var readRegion = false

    /** The country picked with a currency, null until one is picked. */
    val chosenCountry: String?
        get() {
            if (!readRegion) {
                readRegion = true
                chosen = runCatching { regionFile.takeIf { it.exists() }?.readText()?.trim() }.getOrNull()?.takeIf { it.length == 2 }
            }
            return chosen
        }

    val country: String get() = chosenCountry ?: deviceCountry().takeIf { it.length == 2 } ?: "US"

    val currencyCode: String get() = StoreCurrencies.codeFor(country)

    private fun feeds(): StoreFeeds = feeds ?: StoreFeeds(http, country).also { feeds = it }

    /** The lists that page: each gives its next batch for page 1, 2, 3... (an empty batch: that's all of it). */
    private val pagers: Map<String, suspend StoreFeeds.(Int) -> List<StoreItem>> = mapOf(
        "steam:sale" to { p -> steamSearch("specials=1", p) },
        "steam:top" to { p -> steamSearch("filter=topsellers", p) },
        "steam:new" to { p -> steamSearch("filter=popularnew&sort_by=Released_DESC", p) },
        "steam:soon" to { p -> steamSearch("filter=popularcomingsoon", p) },
        "gog:sale" to { p -> gog("order=desc:discount&discounted=eq:true", p) },
        "gog:best" to { p -> gog("order=desc:bestselling", p) },
        "xbox:gamepass" to { p -> gamePass(p) },
        "deals:best" to { p -> deals(p) },
    )

    /** Loads every list unless they're fresh (under 30 minutes, not the offline copy). */
    fun load() {
        if (loadJob?.isActive == true) return
        loadJob = scope.launch {
            if (state.value.lists.isEmpty()) readDisk()
            val current = state.value
            if (current.lists.isNotEmpty() && !current.fromDisk && clock() - current.loadedAt < FRESH_MILLIS) return@launch
            mutableState.update { it.copy(busy = true, country = country) }
            val index = withContext(io) { owned() }
            val source = feeds()
            val jobs = ArrayList<Job>()
            jobs += launch {
                val epic = fetch("epic") { source.epic() } ?: return@launch
                arrive(mapOf("epic:free" to epic.free, "epic:next" to epic.next, "epic:sale" to epic.sale), index)
            }
            pagers.forEach { (key, first) ->
                jobs += launch {
                    val got = fetch(key) { source.first(0) } ?: return@launch
                    arrive(mapOf(key to got), index)
                }
            }
            jobs.joinAll()
            mutableState.update { it.copy(busy = false) }
            writeDisk()
        }
    }

    private suspend fun <T> fetch(key: String, get: suspend () -> T): T? = try {
        withContext(io) { get() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        LumenLog.w(TAG, "Store list failed", "$key: ${e.message}")
        null
    }

    private fun arrive(got: Map<String, List<StoreItem>>, index: StoreOwned) {
        got.keys.forEach {
            nextPage.remove(it)
            exhausted.remove(it)
        }
        mutableState.update { state ->
            state.copy(
                lists = state.lists + got.mapValues { (_, items) -> items.map { it.copy(owned = index.has(it)) } },
                loadedAt = clock(),
                fromDisk = false,
            )
        }
    }

    fun canMore(key: String): Boolean = key in pagers && key in state.value.lists && key !in exhausted && !state.value.fromDisk

    /** The list's next batch, added to its end (the games it already has left out). */
    fun more(key: String) {
        if (!canMore(key) || !paging.add(key)) return
        val page = nextPage[key] ?: 1
        val pager = pagers.getValue(key)
        val source = feeds()
        scope.launch {
            val got = fetch("$key page $page") { source.pager(page) }
            paging.remove(key)
            val list = state.value.lists[key] ?: return@launch
            if (got == null) return@launch
            val have = list.mapTo(HashSet()) { it.store + ":" + it.id }
            val index = withContext(io) { owned() }
            val added = got.filter { have.add(it.store + ":" + it.id) }.map { it.copy(owned = index.has(it)) }
            if (added.isEmpty()) {
                exhausted += key
                return@launch
            }
            nextPage[key] = page + 1
            mutableState.update { it.copy(lists = it.lists + (key to (it.list(key) + added))) }
        }
    }

    /** What [details] already found for [item] this session (maybe nothing), without asking again; null when it hasn't looked. */
    fun knownDetails(item: StoreItem): StoreLookup? {
        val key = detailsKey(item)
        return if (details.containsKey(key)) StoreLookup(details[key]) else null
    }

    private fun detailsKey(item: StoreItem) = item.store + ":" + (item.steamAppId ?: item.id)

    /**
     * More about a game (description, screenshots); cached for the session, null when there's nothing more. A failed
     * request isn't kept, so the next look tries again.
     */
    suspend fun details(item: StoreItem): StoreDetails? {
        val key = detailsKey(item)
        if (details.containsKey(key)) return details[key]
        var failed = false
        val found = try {
            withContext(io) { feeds().details(item) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LumenLog.w(TAG, "Store details failed", "${item.title}: ${e.message}")
            failed = true
            null
        }
        if (!failed) details[key] = found
        return found
    }

    /** A picture big enough for the whole screen behind a game; null when it only has small ones (better dark than blurry). */
    suspend fun bigArt(item: StoreItem): String? = when {
        item.image == null -> null
        item.backdrop != null -> item.backdrop
        item.store == "epic" -> item.image
        item.store == "xbox" -> item.image.replace("?w=960", "?w=1920")
        item.steamAppId != null && item.steamAppId != "0" -> details(item)?.shots?.firstOrNull()
        else -> null
    }

    suspend fun elsewhere(item: StoreItem): StoreElsewhere? = fetch("elsewhere ${item.title}") { feeds().elsewhere(item) }

    /** A few more games from the same store, for the bottom of a game's page. */
    fun moreFrom(item: StoreItem): List<StoreItem> {
        val seen = hashSetOf(storeKey(item.title))
        return state.value.lists.filterKeys { it.startsWith(item.store + ":") }.values.flatten()
            .filter { it.image != null && seen.add(storeKey(it.title)) }
            .take(MORE_FROM)
    }

    /** A new currency: saved, and every list loaded again in its prices. */
    fun setCountry(country: String) {
        val previous = this.country
        chosen = country
        readRegion = true
        scope.launch(io) {
            runCatching {
                folder.mkdirs()
                regionFile.writeText(country)
            }.onFailure { LumenLog.w(TAG, "Store region not saved", it.message) }
        }
        if (country == previous) return
        loadJob?.cancel()
        feeds = null
        nextPage.clear()
        exhausted.clear()
        details.clear()
        mutableState.value = StoreState(country = country)
        scope.launch(io) { cacheFile.delete() }
        load()
    }

    private suspend fun writeDisk() {
        val snapshot = state.value
        if (snapshot.lists.isEmpty() || snapshot.fromDisk) return
        withContext(io) {
            runCatching {
                folder.mkdirs()
                cacheFile.writeText(StoreCache.write(snapshot))
            }.onFailure { LumenLog.w(TAG, "Store cache not written", it.message) }
        }
    }

    private suspend fun readDisk() {
        val saved = withContext(io) {
            runCatching { cacheFile.takeIf { it.exists() }?.readText()?.let(StoreCache::read) }
                .onFailure { LumenLog.w(TAG, "Store cache unreadable", it.message) }
                .getOrNull()
        } ?: return
        if (saved.country != country) return
        mutableState.value = saved.copy(fromDisk = true, busy = false)
    }

    companion object {
        private const val TAG = "LumenStore"
        private const val FRESH_MILLIS = 30 * 60_000L
        private const val MORE_FROM = 14
    }
}

/** The offline copy's file: the lists, when and for which country. */
object StoreCache {
    fun write(state: StoreState): String {
        val lists = JSONObject()
        state.lists.forEach { (key, items) -> lists.put(key, JSONArray(items.map(::itemJson))) }
        return JSONObject().put("at", state.loadedAt).put("country", state.country).put("lists", lists).toString()
    }

    fun read(text: String): StoreState {
        val root = JSONObject(text)
        val lists = root.optJSONObject("lists") ?: JSONObject()
        val map = lists.keys().asSequence().associateWith { key ->
            val array = lists.optJSONArray(key) ?: JSONArray()
            (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(::item) }
        }
        return StoreState(lists = map, loadedAt = root.optLong("at"), country = root.optString("country", "US"))
    }

    private fun itemJson(i: StoreItem): JSONObject = JSONObject()
        .put("store", i.store).put("storeName", i.storeName).put("id", i.id).put("title", i.title)
        .putOpt("image", i.image).putOpt("backdrop", i.backdrop).putOpt("price", i.price).putOpt("oldPrice", i.oldPrice)
        .put("discount", i.discount).put("free", i.free).putOpt("note", i.note).put("link", i.link)
        .putOpt("steamAppId", i.steamAppId).put("owned", i.owned)
        .putOpt("about", i.about).putOpt("genres", i.genres).putOpt("released", i.released)

    private fun item(o: JSONObject): StoreItem? {
        fun opt(key: String) = if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotEmpty() }
        return StoreItem(
            store = opt("store") ?: return null,
            storeName = opt("storeName") ?: return null,
            id = opt("id") ?: return null,
            title = opt("title") ?: return null,
            image = opt("image"),
            backdrop = opt("backdrop"),
            price = opt("price"),
            oldPrice = opt("oldPrice"),
            discount = o.optInt("discount"),
            free = o.optBoolean("free"),
            note = opt("note"),
            link = opt("link")?.takeIf { it.startsWith("https://") } ?: return null,
            steamAppId = opt("steamAppId"),
            owned = o.optBoolean("owned"),
            about = opt("about"),
            genres = opt("genres"),
            released = opt("released"),
        )
    }
}
