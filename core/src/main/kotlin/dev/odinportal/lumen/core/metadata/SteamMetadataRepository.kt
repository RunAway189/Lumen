package dev.odinportal.lumen.core.metadata

import dev.odinportal.lumen.core.diagnostics.LumenLog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Process
import android.util.Log
import dev.odinportal.lumen.core.db.GameEntity
import dev.odinportal.lumen.core.db.LumenDatabase
import dev.odinportal.lumen.core.db.MetadataEntity
import dev.odinportal.lumen.core.db.MetadataMatchEntity
import dev.odinportal.lumen.core.db.MetadataStatus
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.LibraryRepository
import dev.odinportal.lumen.core.settings.MediaDownloads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

object MetadataProviders {
    const val STEAM = "steam"
    const val STEAMGRIDDB = "steamgriddb"
    const val IGDB = "igdb"
    const val LOCAL = "local"
    const val NONE = "none"
}

/**
 * Keyless-first metadata and artwork ingest (ADR-0008, ADR-0015, ADR-0017). One low-priority background worker
 * resolves each game to a Steam app (known appid, else a title search), else to an exactly named IGDB game; a Steam
 * game missing a hero or logo gets IGDB's, SteamGridDB (the user's own key, else the artwork server) fills what is still
 * missing, and the game's own icon is the last resort. Games without a Steam trailer get a YouTube one (looked up at most every 30 days).
 * Derivatives are WebP files in `filesDir/art/<gameId>/`, the result is stored in Room, and the UI only ever reads
 * local files. New and never-fetched games are queued automatically, recently played first. A matched game left
 * without a logo looks for one again on a growing backoff ([IngestPolicy.isLogoRetryDue]), so no state is permanent.
 *
 * Nothing reaches a provider until [mediaDownloads] allows it (Selene's DownloadConsent): with Game art off no image is
 * downloaded (the game's own icon still makes its art) and the row is fetched again once art is wanted; with Trailers
 * off there is no YouTube lookup and [all] carries no trailers, so nothing plays. Withdrawn consent drops the queue and
 * stops the game in progress at its next request; what was downloaded stays.
 */
class SteamMetadataRepository(
    private val context: Context,
    private val database: LumenDatabase,
    private val library: LibraryRepository,
    private val scope: CoroutineScope,
    /** The user's download choices; null until they have been read, which counts as no consent. */
    private val mediaDownloads: StateFlow<MediaDownloads?>,
    /** The build's artwork server ([ArtServer], D-6), used while the user has set none; null or blank for none. */
    private val artServerDefault: String? = null,
    private val artServerHosts: ArtServerHosts = ArtServerHosts(),
    /** The build's game-info relay ([GameInfoRelay], `server/game-info`); null or blank for none (no game info outside Steam). */
    gameInfoServer: String? = null,
    private val http: MetadataHttp = ArtServer.normalize(gameInfoServer)?.let(ArtServer::host).let { relayHost ->
        UrlConnectionHttp(userAgent(context), extraHosts = { artServerHosts.hosts + setOfNotNull(relayHost) })
    },
    private val credentials: CredentialStore = CredentialStore(AndroidKeystoreCipher(), DataStoreSealedStorage(context)),
    private val localArt: LocalArtLoader = AndroidLocalArtLoader(context),
    private val artRoot: File = File(context.filesDir, "art"),
    private val storageCapBytes: Long = ArtMath.STORAGE_CAP_BYTES,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ingestDispatcher: CoroutineDispatcher = lowPriorityDispatcher(),
    private val autoIngest: Boolean = true,
    igdbProvider: (MetadataHttp) -> IgdbProvider = { GameInfoRelay(it, ArtServer.normalize(gameInfoServer), clock = clock) },
    trailerSearchProvider: (MetadataHttp) -> TrailerSearch = { YouTubeTrailerSearch(it) },
) : MetadataRepository {
    private val gameDao = database.gameDao()
    private val metadataDao = database.metadataDao()

    override val all: StateFlow<Map<String, GameMetadata>> = combine(
        metadataDao.observeAll(),
        mediaDownloads.map { it?.trailersAllowed == true }.distinctUntilChanged(),
    ) { rows, trailers ->
        rows.filter { it.status == MetadataStatus.OK }.associate { row ->
            val metadata = MetadataMapping.toMetadata(row)
            row.gameId to if (trailers) metadata else metadata.copy(trailers = emptyList())
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private val ingest = MutableStateFlow<IngestState>(IngestState.Idle)
    override val ingestState: StateFlow<IngestState> = ingest.asStateFlow()

    private val failure = MutableStateFlow<String?>(null)

    /** The last game that failed to ingest and why; it is retried with backoff. */
    val lastFailure: StateFlow<String?> = failure.asStateFlow()

    private val queue = ArrayDeque<String>()
    private val forced = mutableSetOf<String>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val pauseReason = MutableStateFlow<String?>(null)
    private var completed = 0

    /** The game being fetched; a pass that sees it without a row yet must not queue it a second time. */
    @Volatile private var inFlight: String? = null

    private val pending = MutableStateFlow<Set<String>>(emptySet())
    override val artPending: StateFlow<Set<String>> = pending.asStateFlow()

    /**
     * Failed fetches of rows that keep their details while waiting for art (after Clear downloaded media, lost files or
     * Game art turned on): such a row stays OK, so its backoff is kept here rather than in Room.
     */
    private val pendingFailures = ConcurrentHashMap<String, IngestPolicy.PendingFailure>()

    /** The network was unreachable: the queue waits (nothing is marked failed) until [retryDue]. */
    @Volatile private var offline = false
    private var offlineRetries = 0

    /** One look for due games when the earliest backoff ends; only while ingest isn't paused. Guarded by [queue]. */
    private var retryJob: Job? = null
    private var retryAt = Long.MAX_VALUE

    /** Every provider request waits while ingest is paused and stops when downloads are no longer allowed. */
    private val pausingHttp = object : MetadataHttp {
        override suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray {
            awaitRunnable()
            checkAllowed()
            return http.get(url, headers, maxBytes)
        }

        override suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String>, maxBytes: Int): ByteArray {
            awaitRunnable()
            checkAllowed()
            return http.post(url, body, contentType, headers, maxBytes)
        }
    }
    private val igdb: IgdbProvider = igdbProvider(pausingHttp)
    private val trailerSearch: TrailerSearch = trailerSearchProvider(pausingHttp)
    private val steamAppInfo = SteamAppInfoSource(pausingHttp, clock)

    init {
        scope.launch(ingestDispatcher) {
            for (signal in wake) if (!offline) drain()
        }
        if (autoIngest) {
            scope.launch {
                val kinds = mediaDownloads.map { it?.takeIf(MediaDownloads::allowed)?.let { d -> d.gameArt to d.trailers } }.distinctUntilChanged()
                combine(library.games, kinds) { games, wanted -> games to wanted }
                    .collect { (games, wanted) -> if (wanted != null) enqueueDue(games) }
            }
        }
        scope.launch {
            mediaDownloads.collect { if (it?.allowed != true) dropQueue() }
        }
    }

    override fun metadata(gameId: String): Flow<GameMetadata?> = all.map { it[gameId] }.distinctUntilChanged()

    /**
     * Queues games ahead of the automatic backlog; ignored while downloads are not allowed. Without [force] only games
     * with work to do are queued, so the progress counts real downloads. [force] refetches even when metadata exists
     * (manual matches still win).
     */
    override fun requestIngest(gameIds: Collection<String>, force: Boolean) {
        if (gameIds.isEmpty() || wanted() == null) return
        if (force) {
            enqueueFront(gameIds.distinct(), force = true)
            return
        }
        scope.launch(ingestDispatcher) {
            val rows = metadataDao.getAll().associateBy { it.gameId }
            val now = clock()
            val wanted = wanted() ?: return@launch
            val room = roomForEvicted()
            enqueueFront(gameIds.distinct().filter { it != inFlight && isDueFor(rows[it], now, wanted, room) }, force = false)
        }
    }

    private fun enqueueFront(front: List<String>, force: Boolean) {
        if (front.isEmpty()) return
        synchronized(queue) {
            queue.removeAll(front.toSet())
            front.asReversed().forEach { queue.addFirst(it) }
            if (force) forced += front
            publishPending()
        }
        wake.trySend(Unit)
    }

    private fun dropQueue() = synchronized(queue) {
        queue.clear()
        forced.clear()
        publishPending()
    }

    /** Publishes [artPending]; call while holding the queue's lock. */
    private fun publishPending() {
        val ids = inFlight?.let { queue.toSet() + it } ?: queue.toSet()
        if (ids != pending.value) pending.value = ids
    }

    /** The current download choices while downloads are allowed, else null. */
    private fun wanted(): MediaDownloads? = mediaDownloads.value?.takeIf { it.allowed }

    private fun checkAllowed() {
        if (wanted() == null) throw DownloadsStopped()
    }

    /** Downloads were withdrawn while a game was being fetched: it stops there without recording a failure. */
    private class DownloadsStopped : Exception("Downloads are off")

    /** Bytes of downloaded and generated art on disk. */
    suspend fun artBytesOnDisk(): Long = withContext(Dispatchers.IO) {
        artRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /**
     * Deletes every art file and forgets it in Room; details stay. While Game art is on the art is downloaded again,
     * otherwise each game is fetched again once art is turned back on.
     */
    suspend fun clearArt() {
        withContext(ingestDispatcher) {
            artRoot.listFiles()?.forEach { it.deleteRecursively() }
            pendingFailures.clear()
            for (row in metadataDao.getAll()) {
                if (row.status != MetadataStatus.OK) continue
                // evicted art comes back too: the cache is empty now
                metadataDao.upsert(MetadataMapping.withoutArt(row).copy(artEvicted = false))
            }
        }
        offline = false
        if (autoIngest) enqueueDue(library.games.value)
    }

    /**
     * Forgets the art of games whose files are gone (app data restored without `files/art`, or files lost), so the
     * library shows the source's own art instead of empty files, and queues those games to be fetched again. One pass
     * of file checks on the ingest thread; run it after a library refresh. Returns the games that lost their art.
     */
    override suspend fun recoverMissingArt(): List<String> {
        val recovered = withContext(ingestDispatcher) {
            metadataDao.getAll()
                .filter { it.status == MetadataStatus.OK && !it.artEvicted && MetadataMapping.hasMissingArt(it) }
                .mapNotNull { stale ->
                    // Re-read: the worker may have rewritten this game since the scan.
                    val row = metadataDao.get(stale.gameId)?.takeIf { it == stale && it.gameId != inFlight } ?: return@mapNotNull null
                    gameDir(row.gameId).deleteRecursively()
                    metadataDao.upsert(MetadataMapping.withoutArt(row))
                    row.gameId
                }
        }
        if (recovered.isNotEmpty()) {
            Log.i(TAG, "Art files missing for ${recovered.size} games; fetching again")
            requestIngest(recovered)
        }
        return recovered
    }

    override fun setPaused(paused: Boolean, reason: String) {
        if (paused) {
            val why = reason.ifBlank { "Paused" }
            pauseReason.value = why
            ingest.value = IngestState.Paused(why)
            cancelRetry()
        } else {
            val wasPaused = pauseReason.value != null
            pauseReason.value = null
            if (ingest.value is IngestState.Paused && !offline) ingest.value = IngestState.Idle
            // back from a game or the screen: look again for games whose retry came due meanwhile
            if (wasPaused) retryDue() else wake.trySend(Unit)
        }
    }

    /**
     * Queues every game that is due now and restarts a queue that stopped offline. Event-driven (Lumen back in front,
     * a failure's backoff ending while Lumen stays open); nothing is fetched while ingest is paused.
     */
    override fun retryDue() {
        if (!autoIngest) return
        offline = false
        if (ingest.value is IngestState.Paused && pauseReason.value == null) ingest.value = IngestState.Idle
        scope.launch(ingestDispatcher) { enqueueDue(library.games.value) }
        wake.trySend(Unit)
    }

    /** Looks for due games again at [at], unless a look is already set for no later. */
    private fun scheduleRetry(at: Long) {
        if (!autoIngest || pauseReason.value != null) return
        synchronized(queue) {
            if (retryJob?.isActive == true && retryAt <= at) return
            retryJob?.cancel()
            retryAt = at
            retryJob = scope.launch {
                delay((at - clock()).coerceAtLeast(0))
                synchronized(queue) { retryAt = Long.MAX_VALUE }
                if (pauseReason.value == null) retryDue()
            }
        }
    }

    private fun cancelRetry() = synchronized(queue) {
        retryJob?.cancel()
        retryJob = null
        retryAt = Long.MAX_VALUE
    }

    /** Applies [IngestPolicy.pauseReason]: paused while a game is in front, and with the screen off unless charging. */
    fun updateDeviceState(gameInForeground: Boolean, screenOn: Boolean, charging: Boolean) {
        val reason = IngestPolicy.pauseReason(gameInForeground, screenOn, charging)
        setPaused(reason != null, reason.orEmpty())
    }

    /** Stores the user's SteamGridDB key (or removes it with null) and refetches games Steam could not match. */
    suspend fun setSteamGridDbKey(key: String?) {
        credentials.setSteamGridDbKey(key)
        if (key.isNullOrBlank()) return
        val retry = metadataDao.getAll()
            .filter { it.status != MetadataStatus.OK || it.source == MetadataProviders.LOCAL }
            .map { it.gameId }
        requestIngest(retry, force = true)
    }

    /**
     * Stores the user's artwork server address (or removes it with null, leaving the build's default if any) and refetches
     * games Steam could not match. Throws [IllegalArgumentException] for an address that isn't https.
     */
    suspend fun setArtServerUrl(url: String?) {
        credentials.setArtServerUrl(url)
        if (url.isNullOrBlank()) return
        val retry = metadataDao.getAll()
            .filter { it.status != MetadataStatus.OK || it.source == MetadataProviders.LOCAL }
            .map { it.gameId }
        requestIngest(retry, force = true)
    }

    /** The address the user set; null when none (the build's default may still be in use, see [artServerDefault]). */
    suspend fun artServerUrl(): String? = credentials.artServerUrl()

    /** The user's key, else the artwork server (theirs, else the build's), else null: SteamGridDB is not asked. */
    private suspend fun sgdbAccess(): SgdbAccess? {
        val server = credentials.artServerUrl() ?: ArtServer.normalize(artServerDefault)
        artServerHosts.hosts = setOfNotNull(server?.let(ArtServer::host))
        return SgdbAccess.resolve(credentials.steamGridDbKey(), server)
    }

    suspend fun hasSteamGridDbKey(): Boolean = credentials.steamGridDbState() == CredentialState.PRESENT

    /** [CredentialState.NEEDS_REENTRY] when a stored key can no longer be decrypted (e.g. after a device restore). */
    suspend fun steamGridDbKeyState(): CredentialState = credentials.steamGridDbState()

    /** Pins a game to a Steam app, or to "no match" with null, and refetches it. */
    suspend fun setManualMatch(gameId: String, steamAppId: Int?) {
        require(steamAppId == null || steamAppId > 0) { "Steam app ids are positive" }
        metadataDao.upsertMatch(
            MetadataMatchEntity(
                gameId = gameId,
                provider = if (steamAppId == null) MetadataProviders.NONE else MetadataProviders.STEAM,
                providerId = steamAppId?.toString(),
                matchedTitle = null,
                manual = true,
                updatedAt = clock(),
            ),
        )
        requestIngest(listOf(gameId), force = true)
    }

    suspend fun clearManualMatch(gameId: String) {
        metadataDao.deleteMatch(gameId)
        requestIngest(listOf(gameId), force = true)
    }

    override fun markTrailerUnplayable(gameId: String, youtubeId: String) {
        scope.launch(ingestDispatcher) {
            val row = metadataDao.get(gameId) ?: return@launch
            val trailers = MetadataMapping.decodeTrailers(row.trailersJson)
            if (trailers.none { it.youtubeId == youtubeId }) return@launch
            LumenLog.w(TAG, "YouTube trailer cannot be embedded; dropped", "$youtubeId of $gameId")
            metadataDao.upsert(
                row.copy(
                    trailersJson = MetadataMapping.encodeTrailers(trailers.filterNot { it.youtubeId == youtubeId }),
                    trailerCheckedAt = clock(),
                ),
            )
        }
    }

    private suspend fun enqueueDue(games: List<GameEntry>) {
        if (games.isEmpty()) return
        val rows = metadataDao.getAll().associateBy { it.gameId }
        val now = clock()
        val wanted = wanted() ?: return
        val room = roomForEvicted()
        val due = games
            .filter { isDueFor(rows[it.id], now, wanted, room) || IngestPolicy.isStaleStreamHostApp(it.source.name, it.title, rows[it.id]) }
            .sortedWith(compareByDescending<GameEntry> { it.lastPlayedAtMillis ?: Long.MIN_VALUE })
            .map { it.id }
        // a failure still in its backoff: look again when it ends (only while Lumen stays open)
        val ids = games.mapTo(HashSet()) { it.id }
        nextRetryAt(rows.values.filter { it.gameId in ids }, now)?.let(::scheduleRetry)
        if (due.isEmpty()) return
        synchronized(queue) {
            due.filterNot { it in queue || it == inFlight }.forEach { queue.addLast(it) }
            publishPending()
        }
        wake.trySend(Unit)
    }

    /** The earliest time a failed game of [rows] is due again, or null when none is waiting. */
    private fun nextRetryAt(rows: Collection<MetadataEntity>, now: Long): Long? {
        val errors = rows.filter { it.status == MetadataStatus.ERROR }.map(IngestPolicy::errorRetryAt)
        val pendingArt = rows.mapNotNull { row ->
            pendingFailures[row.gameId]
                ?.takeIf { row.status == MetadataStatus.OK && row.fetchedAtMillis == IngestPolicy.ART_PENDING_FETCHED_AT }
                ?.let { it.atMillis + IngestPolicy.errorBackoff(it.attempts) }
        }
        return (errors + pendingArt).filter { it > now }.minOrNull()
    }

    /** Whether evicted art may come back: the art on disk is well under the cap ([IngestPolicy.EVICTED_REFETCH_SHARE]). */
    private suspend fun roomForEvicted(): Boolean =
        metadataDao.artUsage().sumOf { it.artBytes } < storageCapBytes * IngestPolicy.EVICTED_REFETCH_SHARE

    private fun poll(): Pair<String, Boolean>? = synchronized(queue) {
        val id = queue.removeFirstOrNull() ?: return null
        inFlight = id
        publishPending()
        id to forced.remove(id)
    }

    private fun finishInFlight() = synchronized(queue) {
        inFlight = null
        publishPending()
    }

    /** Puts [gameId] back at the front of the queue: it wasn't fetched (the network was down). */
    private fun requeue(gameId: String, force: Boolean) = synchronized(queue) {
        queue.remove(gameId)
        queue.addFirst(gameId)
        if (force) forced += gameId
        publishPending()
    }

    private fun queued(): Int = synchronized(queue) { queue.size }

    private suspend fun drain() {
        while (true) {
            awaitRunnable()
            val wanted = wanted()
            if (wanted == null) {
                dropQueue()
                break
            }
            val (gameId, force) = poll() ?: break
            var wentOffline = false
            try {
                val row = metadataDao.get(gameId)
                val game = gameDao.get(gameId)
                val title = game?.let { it.customTitle ?: it.title }
                val staleHostApp = game != null &&
                    IngestPolicy.isStaleStreamHostApp(game.source, game.customTitle?.takeIf { it.isNotBlank() } ?: game.title, row)
                if (!force && !staleHostApp && !isDueFor(row, clock(), wanted, roomForEvicted())) continue
                ingest.value = IngestState.Running(completed, completed + queued() + 1, title)
                try {
                    ingestOne(gameId, force)
                    pendingFailures.remove(gameId)
                    offlineRetries = 0
                } catch (e: CancellationException) {
                    throw e
                } catch (_: DownloadsStopped) {
                    dropQueue()
                    break
                } catch (e: Exception) {
                    if (isOffline(e)) {
                        // every game would fail the same way: keep the queue for later instead of marking them all failed
                        Log.i(TAG, "Network unreachable; media downloads wait")
                        wentOffline = true
                    } else {
                        failure.value = "${title ?: gameId}: ${e.message ?: e.javaClass.simpleName}"
                        recordError(gameId)
                    }
                }
            } finally {
                finishInFlight()
            }
            if (wentOffline) {
                requeue(gameId, force)
                offline = true
                completed = 0
                ingest.value = IngestState.Paused(IngestPolicy.PAUSE_OFFLINE)
                scheduleRetry(clock() + IngestPolicy.offlineRetryDelay(offlineRetries++))
                return
            }
            completed++
        }
        completed = 0
        if (pauseReason.value == null) ingest.value = IngestState.Idle
    }

    /** A failure saying the device couldn't reach the network at all, rather than one provider failing. */
    private fun isOffline(e: Throwable): Boolean {
        var cause: Throwable? = e
        while (cause != null) {
            if (cause is UnknownHostException || cause is ConnectException || cause is NoRouteToHostException) return true
            if (cause is SocketTimeoutException && cause.message?.contains("connect", ignoreCase = true) == true) return true
            cause = cause.cause
        }
        return false
    }

    /**
     * Waits while ingest is paused. Also returns when downloads are withdrawn, so the caller's consent check stops a
     * game that was in flight instead of leaving it in [artPending] until the pause ends.
     */
    private suspend fun awaitRunnable() {
        val reason = pauseReason.value ?: return
        ingest.value = IngestState.Paused(reason)
        combine(pauseReason, mediaDownloads) { paused, downloads -> paused == null || downloads?.allowed != true }.first { it }
    }

    private fun isTrailerLookupDue(row: MetadataEntity?, now: Long): Boolean =
        row != null && IngestPolicy.isTrailerLookupDue(row, MetadataMapping.decodeTrailers(row.trailersJson), now)

    private fun isDueFor(row: MetadataEntity?, now: Long, wanted: MediaDownloads, roomForEvicted: Boolean): Boolean =
        IngestPolicy.isDue(row, now, wanted.gameArt, roomForEvicted, row?.let { pendingFailures[it.gameId] }) ||
            (wanted.gameArt && row != null && IngestPolicy.isLogoRetryDue(row, now)) ||
            (wanted.trailers && isTrailerLookupDue(row, now))

    private suspend fun recordError(gameId: String) {
        val existing = metadataDao.get(gameId)
        if (existing?.status == MetadataStatus.OK) {
            // the row keeps its details; one still waiting for its art backs off in memory instead
            if (existing.fetchedAtMillis == IngestPolicy.ART_PENDING_FETCHED_AT || existing.artEvicted) {
                val attempts = (pendingFailures[gameId]?.attempts ?: 0) + 1
                val at = clock()
                pendingFailures[gameId] = IngestPolicy.PendingFailure(attempts, at)
                scheduleRetry(at + IngestPolicy.errorBackoff(attempts))
            }
            return
        }
        scheduleRetry(clock() + IngestPolicy.errorBackoff((existing?.attempts ?: 0) + 1))
        metadataDao.upsert(MetadataMapping.statusRow(gameId, MetadataStatus.ERROR, (existing?.attempts ?: 0) + 1, clock()))
    }

    private data class Match(
        val provider: String,
        val providerId: String?,
        val title: String?,
        val byTitle: Boolean,
        val igdbId: Long? = null,
    )

    private data class Collected(
        val source: String,
        val description: String? = null,
        val developer: String? = null,
        val publisher: String? = null,
        val releaseDate: String? = null,
        val genres: List<String> = emptyList(),
        val coverUrls: List<String> = emptyList(),
        val heroUrls: List<String> = emptyList(),
        val logoUrls: List<String> = emptyList(),
        val squareUrls: List<String> = emptyList(),
        val headerUrl: String? = null,
        val screenshotUrls: List<String> = emptyList(),
        val trailers: List<Trailer> = emptyList(),
        val sgdbGameId: Long? = null,
        val criticScore: Int? = null,
        val communityScore: Int? = null,
        /** The Steam app the game is (or IGDB links it to), whose app info can name art the store doesn't. */
        val steamAppId: Int? = null,
    ) {
        /** The text and trailer streams without a single image URL: what is kept with Game art off. */
        fun withoutImages(): Collected = copy(
            coverUrls = emptyList(),
            heroUrls = emptyList(),
            logoUrls = emptyList(),
            squareUrls = emptyList(),
            headerUrl = null,
            screenshotUrls = emptyList(),
            trailers = trailers.map { it.copy(posterUri = null) },
            sgdbGameId = null,
            steamAppId = null,
        )
    }

    private suspend fun ingestOne(gameId: String, force: Boolean) {
        val wanted = wanted() ?: throw DownloadsStopped()
        val game = gameDao.get(gameId) ?: return
        val existing = metadataDao.get(gameId)
        val title = game.customTitle?.takeIf { it.isNotBlank() } ?: game.title
        val staleHostApp = IngestPolicy.isStaleStreamHostApp(game.source, title, existing) && metadataDao.match(gameId)?.manual != true
        if (!force && !staleHostApp && !IngestPolicy.isDue(existing, clock(), wanted.gameArt, roomForEvicted())) {
            if (wanted.gameArt && existing != null && IngestPolicy.isLogoRetryDue(existing, clock())) {
                refreshLogo(existing, game, title, sgdbAccess())
            }
            val current = metadataDao.get(gameId)
            if (wanted.trailers && current != null && isTrailerLookupDue(current, clock())) {
                refreshYoutubeTrailer(current, title, posters = wanted.gameArt)
            }
            return
        }
        val sgdb = if (wanted.gameArt) sgdbAccess() else null

        var match = resolveMatch(game, title, sgdb, force)
        var collected = collect(match, title, sgdb)
        if (collected == null && match.provider == MetadataProviders.STEAM && match.byTitle) {
            match = searchIgdbFor(game, title)
                ?: sgdb?.let { searchSgdb(title, it) }
                ?: Match(MetadataProviders.NONE, null, null, byTitle = true)
            saveMatch(gameId, match)
            collected = collect(match, title, sgdb)
        }
        if (!wanted.gameArt) collected = collected?.withoutImages()
        var trailerCheckedAt = 0L
        if (collected != null && collected.trailers.isEmpty() && wanted.trailers) {
            val lookup = youtubeTrailers(title, existing)
            trailerCheckedAt = lookup.checkedAt
            val found = if (wanted.gameArt) lookup.trailers else lookup.trailers.map { it.copy(posterUri = null) }
            collected = collected.copy(trailers = found)
        }
        val igdbGap = if (wanted.gameArt && collected?.source == MetadataProviders.STEAM) steamGapFiller(gameId, title, match.igdbId) else null

        val local = localArt.load(game)
        if (collected == null && local == null) {
            // a host app's old store data goes even with no box art to replace it
            if (existing?.status != MetadataStatus.OK || staleHostApp) {
                metadataDao.upsert(MetadataMapping.statusRow(gameId, MetadataStatus.NOT_FOUND, 0, clock()))
            }
            return
        }

        val now = clock()
        val stamp = now.toString(36)
        val gameDir = gameDir(gameId)
        val dir = File(gameDir, stamp)
        val built = try {
            buildArt(dir, collected, local, sgdb, igdbGap)
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
        evictFor(gameId, built.bytes)
        val metadata = GameMetadata(
            gameId = gameId,
            description = collected?.description,
            developer = collected?.developer,
            publisher = collected?.publisher,
            releaseDate = collected?.releaseDate,
            genres = collected?.genres.orEmpty(),
            coverUri = built.cover,
            squareUri = built.square,
            heroUri = built.hero,
            heroBlurUri = built.heroBlur,
            logoUri = built.logo,
            screenshotUris = built.screenshots,
            screenshotFullUris = built.screenshotsFull,
            trailers = built.trailers,
            dominantColor = built.dominantColor,
            heroBrightness = built.heroBrightness,
            source = collected?.source ?: MetadataProviders.LOCAL,
            fetchedAtMillis = if (wanted.gameArt) now else IngestPolicy.ART_PENDING_FETCHED_AT,
            criticScore = collected?.criticScore,
            communityScore = collected?.communityScore,
        )
        metadataDao.upsert(MetadataMapping.toEntity(metadata, built.bytes, trailerCheckedAt = trailerCheckedAt))
        gameDir.listFiles()?.filter { it.name != stamp }?.forEach { it.deleteRecursively() }
    }

    private suspend fun resolveMatch(game: GameEntity, title: String, sgdb: SgdbAccess?, force: Boolean): Match {
        val knownAppId = IngestPolicy.steamAppIdOf(game)
        val stored = metadataDao.match(game.id)
        // a streaming host's own app (Desktop...): Moonlight's box art only, never a game of the same name
        if (stored?.manual != true && IngestPolicy.isStreamHostApp(game.source, title)) {
            return Match(MetadataProviders.NONE, null, null, byTitle = true).also { saveMatch(game.id, it) }
        }
        if (stored != null && (stored.manual || (!force && stored.provider != MetadataProviders.NONE))) {
            return Match(
                stored.provider,
                stored.providerId,
                stored.matchedTitle,
                byTitle = !stored.manual && knownAppId == null,
                igdbId = stored.igdbId,
            )
        }
        // a ROM's art comes only from games on its console (Steam's store and SteamGridDB don't know consoles)
        val romPlatforms = dev.odinportal.lumen.core.library.Emulation.igdbPlatformsFor(game.source, game.launchExtras)
        val match = when {
            knownAppId != null -> Match(MetadataProviders.STEAM, knownAppId.toString(), title, byTitle = false)
            romPlatforms != null -> searchIgdb(title, romPlatforms) ?: Match(MetadataProviders.NONE, null, null, byTitle = true)
            else -> searchSteam(title)
                ?: searchIgdbFor(game, title)
                ?: sgdb?.let { searchSgdb(title, it) }
                ?: Match(MetadataProviders.NONE, null, null, byTitle = true)
        }
        saveMatch(game.id, match)
        return match
    }

    private suspend fun saveMatch(gameId: String, match: Match) {
        val stored = metadataDao.match(gameId)
        if (stored?.manual == true) return
        metadataDao.upsertMatch(
            MetadataMatchEntity(gameId, match.provider, match.providerId, match.title, manual = false, updatedAt = clock(), igdbId = match.igdbId),
        )
    }

    private suspend fun collect(match: Match, title: String, sgdb: SgdbAccess?): Collected? = when (match.provider) {
        MetadataProviders.STEAM -> collectSteam(match.providerId!!.toInt(), sgdb, match.byTitle)
        MetadataProviders.IGDB -> collectIgdb(match.providerId!!.toLong(), title, sgdb)
        MetadataProviders.STEAMGRIDDB -> sgdb?.let { collectSgdb(match.providerId!!.toLong(), it) }
        else -> null
    }

    /** The exactly named IGDB game (Selene's normalisation), trying the name without tags or marks second. */
    private suspend fun searchIgdb(title: String, platforms: Set<String>? = null): Match? {
        for (name in listOf(title, TitleMatcher.plainer(title)).filter { it.isNotBlank() }.distinct()) {
            val id = igdb.findExact(name, platforms) ?: continue
            return Match(MetadataProviders.IGDB, id.toString(), name, byTitle = true, igdbId = id)
        }
        return null
    }

    /**
     * [searchIgdb], then for an Android app the IGDB game that links to its package on Google Play, so a launcher label
     * that differs from IGDB's name still finds the game (and only that game).
     */
    private suspend fun searchIgdbFor(game: GameEntity, title: String): Match? {
        searchIgdb(title)?.let { return it }
        if (game.source != GameSource.ANDROID_NATIVE.name || game.packageName.isBlank()) return null
        for (name in listOf(title, TitleMatcher.plainer(title)).filter { it.isNotBlank() }.distinct()) {
            val id = igdb.findByPackage(name, game.packageName) ?: continue
            return Match(MetadataProviders.IGDB, id.toString(), name, byTitle = true, igdbId = id)
        }
        return null
    }

    /**
     * IGDB's hero and logo for a Steam game whose own are missing, fetched only when a gap shows up and at most once.
     * IGDB failing here must not lose the Steam metadata, so it is reported and treated as no fill.
     */
    private fun steamGapFiller(gameId: String, title: String, knownIgdbId: Long?): suspend () -> IgdbGame? {
        var fetched = false
        var result: IgdbGame? = null
        return gap@{
            if (fetched) return@gap result
            fetched = true
            val game = try {
                val id = knownIgdbId ?: searchIgdb(title)?.igdbId
                id?.let { igdb.game(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                reportSideFailure("IGDB gap fill for $title", e)
                null
            }
            if (game != null && game.id != knownIgdbId) metadataDao.setIgdbId(gameId, game.id)
            result = game
            game
        }
    }

    private class TrailerLookup(val trailers: List<Trailer>, val checkedAt: Long)

    /** The stored YouTube trailer while its lookup is under 30 days old, else a new lookup. */
    private suspend fun youtubeTrailers(title: String, existing: MetadataEntity?): TrailerLookup {
        val now = clock()
        if (existing != null && now - existing.trailerCheckedAt < IngestPolicy.TRAILER_LOOKUP_MS) {
            val kept = MetadataMapping.decodeTrailers(existing.trailersJson)
                .mapNotNull { trailer -> trailer.youtubeId?.let { trailer.copy(posterUri = YouTubeTrailers.posterUrl(it)) } }
            return TrailerLookup(kept, existing.trailerCheckedAt)
        }
        return try {
            TrailerLookup(listOfNotNull(trailerSearch.find(title)), now)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            reportSideFailure("YouTube trailer for $title", e)
            TrailerLookup(emptyList(), IngestPolicy.failedTrailerLookupStamp(now))
        } catch (e: JSONException) {
            reportSideFailure("YouTube trailer for $title", e)
            TrailerLookup(emptyList(), IngestPolicy.failedTrailerLookupStamp(now))
        }
    }

    /**
     * A trailer-only pass for a game whose metadata is current: the art stays, the trailer is replaced, and its poster
     * too when [posters] (Game art on).
     */
    private suspend fun refreshYoutubeTrailer(row: MetadataEntity, title: String, posters: Boolean) {
        val lookup = youtubeTrailers(title, row.copy(trailerCheckedAt = 0))
        val artDir = (row.heroUri ?: row.coverUri)?.takeIf { posters }
            ?.let { Uri.parse(it).path }?.let { File(it).parentFile }?.takeIf { it.isDirectory }
        var bytes = row.artBytes
        val trailers = lookup.trailers.mapIndexed { index, trailer ->
            val bitmap = if (artDir != null) trailer.posterUri?.let { downloadFirst(listOf(it), Derivative.TRAILER_POSTER) } else null
            val poster = bitmap?.let {
                val file = File(artDir, "trailer_yt_$index.webp")
                bytes -= file.length()
                bytes += ArtProcessor.writeWebp(
                    ArtProcessor.centerCropTo(it, Derivative.TRAILER_POSTER.width, Derivative.TRAILER_POSTER.height),
                    file,
                    false,
                )
                Uri.fromFile(file).toString()
            }
            trailer.copy(posterUri = poster)
        }
        val current = metadataDao.get(row.gameId) ?: return
        metadataDao.upsert(
            current.copy(
                trailersJson = MetadataMapping.encodeTrailers(trailers),
                trailerCheckedAt = lookup.checkedAt,
                artBytes = bytes,
            ),
        )
    }

    private fun reportSideFailure(what: String, e: Exception) {
        LumenLog.w(TAG, "Side lookup failed", what, e)
        failure.value = "$what: ${e.message ?: e.javaClass.simpleName}"
    }

    private suspend fun searchSteam(title: String): Match? {
        val names = listOf(title, TitleMatcher.plainer(title)).filter { it.isNotBlank() }.distinct()
        for (name in names) {
            val candidates = SteamStore.parseSearch(fetchText(SteamStore.searchUrl(name)))
            val id = TitleMatcher.select(name, candidates) ?: continue
            return Match(MetadataProviders.STEAM, id, candidates.first { it.id == id }.name, byTitle = true)
        }
        return null
    }

    private suspend fun searchSgdb(title: String, sgdb: SgdbAccess): Match? {
        for (name in listOf(title, TitleMatcher.plainer(title)).filter { it.isNotBlank() }.distinct()) {
            val json = fetchTextOrNull(SteamGridDb.searchUrl(name, sgdb.apiBase), sgdb.headers) ?: continue
            val id = SteamGridDb.parseSearchExact(json, name) ?: continue
            return Match(MetadataProviders.STEAMGRIDDB, id.toString(), name, byTitle = true)
        }
        return null
    }

    private suspend fun collectSteam(appId: Int, sgdb: SgdbAccess?, byTitle: Boolean): Collected? {
        val details = fetchTextOrNull(SteamStore.appDetailsUrl(appId))?.let { SteamStore.parseAppDetails(appId, it) }
        if (byTitle && (details == null || (details.type != null && details.type != "game"))) return null
        val assets = fetchTextOrNull(SteamStore.getItemsUrl(appId))?.let(SteamStore::parseAssets)
        val sgdbGameId = sgdb?.let {
            optional("SteamGridDB lookup") { fetchTextOrNull(SteamGridDb.steamGameUrl(appId, it.apiBase), it.headers)?.let(SteamGridDb::parseGameId) }
        }
        val squares = if (sgdb != null && sgdbGameId != null) sgdbExtras(SteamGridDb.gridsUrl(sgdbGameId, square = true, sgdb.apiBase), sgdb) else emptyList()
        return Collected(
            source = MetadataProviders.STEAM,
            description = details?.description,
            developer = details?.developer,
            publisher = details?.publisher,
            releaseDate = details?.releaseDate,
            genres = details?.genres.orEmpty(),
            coverUrls = SteamStore.assetCandidates(
                appId, assets, listOf("library_capsule_2x", "library_capsule"), listOf("library_600x900_2x.jpg", "library_600x900.jpg"),
            ),
            heroUrls = SteamStore.assetCandidates(
                appId, assets, listOf("library_hero_2x", "library_hero"), listOf("library_hero_2x.jpg", "library_hero.jpg"),
            ),
            logoUrls = SteamStore.assetCandidates(appId, assets, listOf("library_logo_2x", "library_logo"), STEAM_LOGO_FILES),
            squareUrls = squares.map { it.url },
            headerUrl = details?.headerUrl ?: SteamStore.assetCandidates(appId, assets, listOf("header"), listOf("header.jpg")).first(),
            screenshotUrls = details?.screenshots.orEmpty(),
            trailers = details?.trailers.orEmpty(),
            sgdbGameId = sgdbGameId,
            criticScore = details?.metacritic,
            steamAppId = appId,
        )
    }

    private suspend fun collectSgdb(sgdbGameId: Long, sgdb: SgdbAccess): Collected {
        val grids = sgdbImages(SteamGridDb.gridsUrl(sgdbGameId, square = false, sgdb.apiBase), sgdb)
        val squares = sgdbImages(SteamGridDb.gridsUrl(sgdbGameId, square = true, sgdb.apiBase), sgdb)
        val heroes = SteamGridDb.sharpestHeroesFirst(sgdbImages(SteamGridDb.heroesUrl(sgdbGameId, sgdb.apiBase), sgdb))
        val logos = sgdbImages(SteamGridDb.logosUrl(sgdbGameId, sgdb.apiBase), sgdb).filter { it.mime != "image/jpeg" }
        return Collected(
            source = MetadataProviders.STEAMGRIDDB,
            coverUrls = grids.map { it.url }.take(MAX_CANDIDATES),
            heroUrls = heroes.map { it.url }.take(MAX_CANDIDATES),
            logoUrls = logos.map { it.url }.take(MAX_CANDIDATES),
            squareUrls = squares.map { it.url }.take(MAX_CANDIDATES),
            sgdbGameId = sgdbGameId,
        )
    }

    private suspend fun collectIgdb(igdbId: Long, title: String, sgdb: SgdbAccess?): Collected? {
        val game = igdb.game(igdbId) ?: return null
        val sgdbGameId = sgdb?.let { optional("SteamGridDB search") { searchSgdb(title, it)?.providerId?.toLong() } }
        val squares = if (sgdb != null && sgdbGameId != null) sgdbExtras(SteamGridDb.gridsUrl(sgdbGameId, square = true, sgdb.apiBase), sgdb) else emptyList()
        return Collected(
            source = MetadataProviders.IGDB,
            description = game.summary,
            developer = game.developer,
            publisher = game.publisher,
            releaseDate = game.releaseDate,
            genres = game.genres,
            coverUrls = listOfNotNull(game.coverUrl),
            heroUrls = game.heroUrls.take(MAX_IGDB_HEROES),
            // IGDB's logos, then the unhashed logo of the Steam app IGDB links the game to (an Android port of a Steam game)
            logoUrls = game.logoUrls + game.steamAppId?.let { SteamStore.assetCandidates(it, null, emptyList(), STEAM_LOGO_FILES) }.orEmpty(),
            squareUrls = squares.map { it.url }.take(MAX_CANDIDATES),
            screenshotUrls = game.screenshotUrls,
            sgdbGameId = sgdbGameId,
            criticScore = game.criticScore,
            communityScore = game.communityScore,
            steamAppId = game.steamAppId,
        )
    }

    private suspend fun sgdbImages(url: String, sgdb: SgdbAccess): List<SgdbImage> =
        fetchTextOrNull(url, sgdb.headers)?.let(SteamGridDb::parseImages).orEmpty()

    /** [sgdbImages] filling a gap another provider left: SteamGridDB (or the artwork server) failing costs nothing. */
    private suspend fun sgdbExtras(url: String, sgdb: SgdbAccess): List<SgdbImage> =
        optional("SteamGridDB images") { sgdbImages(url, sgdb) }.orEmpty()

    /**
     * [block], or null when it fails for any reason but the network being down: an extra (a screenshot, a trailer poster,
     * a SteamGridDB gap fill) that fails once never costs the game its cover. The network being down still stops the
     * game, so the queue waits for it instead of storing a game without its pictures.
     */
    private suspend fun <T> optional(what: String, block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        if (isOffline(e)) throw e
        LumenLog.w(TAG, "$what failed", e.message)
        null
    } catch (e: JSONException) {
        LumenLog.w(TAG, "$what failed", e.message)
        null
    }

    private class BuiltArt(
        val cover: String?,
        val square: String?,
        val hero: String?,
        val heroBlur: String?,
        val logo: String?,
        val screenshots: List<String>,
        val screenshotsFull: List<String>,
        val trailers: List<Trailer>,
        val dominantColor: Int?,
        val heroBrightness: Float?,
        val bytes: Long,
    )

    private suspend fun buildArt(
        dir: File,
        collected: Collected?,
        local: LocalArt?,
        sgdb: SgdbAccess?,
        igdbGap: (suspend () -> IgdbGame?)?,
    ): BuiltArt {
        var bytes = 0L
        fun write(bitmap: Bitmap, name: String, alpha: Boolean = false): String {
            val file = File(dir, name)
            bytes += ArtProcessor.writeWebp(bitmap, file, alpha)
            return Uri.fromFile(file).toString()
        }

        val c = collected
        val sgdbGameId = c?.sgdbGameId?.takeIf { sgdb != null && c.source != MetadataProviders.STEAMGRIDDB }
        var coverSource = c?.let { downloadFirst(it.coverUrls, Derivative.COVER) }
        if (coverSource == null && c != null) coverSource = downloadFirst(appInfoUrls(c, SteamLibraryArt::capsule, c.coverUrls), Derivative.COVER)
        if (coverSource == null && sgdbGameId != null) {
            val grids = sgdbExtras(SteamGridDb.gridsUrl(sgdbGameId, square = false, sgdb!!.apiBase), sgdb)
            coverSource = optional("SteamGridDB cover") { downloadFirst(grids.map { it.url }.take(MAX_CANDIDATES), Derivative.COVER) }
        }
        if (coverSource == null) coverSource = local?.takeIf { it.isCover }?.bitmap
        val screenshotUrls = c?.screenshotUrls.orEmpty().take(MAX_SCREENSHOTS)
        var firstScreenshot: Bitmap? = null
        var heroSource = c?.let { downloadFirst(it.heroUrls, Derivative.HERO) }
        if (heroSource == null && c != null) heroSource = downloadFirst(appInfoUrls(c, SteamLibraryArt::hero, c.heroUrls), Derivative.HERO)
        if (heroSource == null && igdbGap != null) {
            heroSource = igdbGap()?.let { downloadFirst(it.heroUrls.take(MAX_IGDB_HEROES), Derivative.HERO) }
        }
        if (heroSource == null && sgdbGameId != null) {
            val heroes = SteamGridDb.sharpestHeroesFirst(sgdbExtras(SteamGridDb.heroesUrl(sgdbGameId, sgdb!!.apiBase), sgdb))
            heroSource = optional("SteamGridDB hero") { downloadFirst(heroes.map { it.url }.take(MAX_CANDIDATES), Derivative.HERO) }
        }
        if (heroSource == null && screenshotUrls.isNotEmpty()) {
            firstScreenshot = optional("Screenshot") { downloadFirst(listOf(screenshotUrls.first()), Derivative.SCREENSHOT_FULL) }
            heroSource = firstScreenshot
        }
        val squareSource = c?.let { optional("Square art") { downloadFirst(it.squareUrls, Derivative.SQUARE) } }
        val logoSource = findLogo(c, igdbGap, sgdb)
        val header = if (coverSource == null || heroSource == null) c?.headerUrl?.let { optional("Header") { downloadFirst(listOf(it), Derivative.SQUARE) } } else null
        val icon = local?.takeIf { !it.isCover }?.bitmap

        val tintSource = coverSource ?: heroSource ?: squareSource ?: icon ?: header
        val tint = tintSource?.let { ArtMath.dominantColor(ArtProcessor.samplePixels(it, 32, 32)) }

        val coverOut = when {
            coverSource != null -> ArtProcessor.centerCropTo(coverSource, Derivative.COVER.width, Derivative.COVER.height)
            icon != null -> ArtProcessor.composed(icon, Derivative.COVER.width, Derivative.COVER.height, tint, ICON_FRACTION)
            header != null -> ArtProcessor.composed(header, Derivative.COVER.width, Derivative.COVER.height, tint, WIDE_FRACTION)
            squareSource != null -> ArtProcessor.composed(squareSource, Derivative.COVER.width, Derivative.COVER.height, tint, WIDE_FRACTION)
            else -> null
        }
        val squareOut = when {
            squareSource != null -> ArtProcessor.centerCropTo(squareSource, Derivative.SQUARE.width, Derivative.SQUARE.height)
            coverSource != null -> ArtProcessor.smartSquare(coverSource, Derivative.SQUARE.width)
            icon != null -> ArtProcessor.centerCropTo(icon, Derivative.SQUARE.width, Derivative.SQUARE.height)
            header != null -> ArtProcessor.composed(header, Derivative.SQUARE.width, Derivative.SQUARE.height, tint, WIDE_FRACTION)
            else -> null
        }
        val heroOut = when {
            heroSource != null -> ArtProcessor.centerCropTo(heroSource, Derivative.HERO.width, Derivative.HERO.height)
            else -> (icon ?: coverSource ?: header ?: squareSource)
                ?.let { ArtProcessor.backdrop(it, Derivative.HERO.width, Derivative.HERO.height, tint) }
        }

        val cover = coverOut?.let { write(it, "cover.webp") }
        val square = squareOut?.let { write(it, "square.webp") }
        val hero = heroOut?.let { write(it, "hero.webp") }
        val heroBlur = heroOut?.let {
            write(ArtProcessor.blurred(it, Derivative.HERO_BLUR.width, Derivative.HERO_BLUR.height, HERO_BLUR_RADIUS), "hero_blur.webp")
        }
        val heroBrightness = heroOut?.let { ArtMath.brightness(ArtProcessor.samplePixels(it, 64, 36)) }
        val logo = logoSource?.let { write(ArtProcessor.fitTo(it, Derivative.LOGO.width, Derivative.LOGO.height), "logo.webp", alpha = true) }
        if (heroSource !== firstScreenshot) heroSource?.recycle()

        val thumbs = mutableListOf<String>()
        val fulls = mutableListOf<String>()
        screenshotUrls.forEachIndexed { index, url ->
            val shot = (if (index == 0) firstScreenshot?.takeUnless { it.isRecycled } else null)
                ?: optional("Screenshot") { downloadFirst(listOf(url), Derivative.SCREENSHOT_FULL) }
                ?: return@forEachIndexed
            thumbs += write(
                ArtProcessor.centerCropTo(shot, Derivative.SCREENSHOT_THUMB.width, Derivative.SCREENSHOT_THUMB.height),
                "shot_$index.webp",
            )
            if (index < MAX_FULL_SCREENSHOTS) {
                fulls += write(
                    ArtProcessor.centerCropTo(shot, Derivative.SCREENSHOT_FULL.width, Derivative.SCREENSHOT_FULL.height),
                    "shot_${index}_full.webp",
                )
            }
            shot.recycle()
        }

        val trailers = c?.trailers.orEmpty().mapIndexed { index, trailer ->
            val poster = trailer.posterUri
                ?.takeIf { index < MAX_TRAILER_POSTERS }
                ?.let { optional("Trailer poster") { downloadFirst(listOf(it), Derivative.TRAILER_POSTER) } }
                ?.let { write(ArtProcessor.centerCropTo(it, Derivative.TRAILER_POSTER.width, Derivative.TRAILER_POSTER.height), "trailer_$index.webp") }
            trailer.copy(posterUri = poster)
        }

        return BuiltArt(
            cover = cover,
            square = square,
            hero = hero,
            heroBlur = heroBlur,
            logo = logo,
            screenshots = thumbs,
            screenshotsFull = fulls,
            trailers = trailers,
            dominantColor = tint,
            heroBrightness = heroBrightness,
            bytes = bytes,
        )
    }

    /**
     * The first see-through logo: the provider's own, then the one Steam's app info names (hashed folders), then IGDB's
     * for a Steam game ([igdbGap]), then SteamGridDB's with the user's key.
     */
    private suspend fun findLogo(c: Collected?, igdbGap: (suspend () -> IgdbGame?)?, sgdb: SgdbAccess?): Bitmap? {
        var logo = c?.let { downloadFirst(it.logoUrls, Derivative.LOGO) }
        if (logo == null && c != null) logo = downloadFirst(appInfoUrls(c, SteamLibraryArt::logo, c.logoUrls), Derivative.LOGO)
        if (logo == null && igdbGap != null) {
            logo = igdbGap()?.let { downloadFirst(it.logoUrls, Derivative.LOGO) }
        }
        val sgdbGameId = c?.sgdbGameId?.takeIf { sgdb != null && c.source != MetadataProviders.STEAMGRIDDB }
        if (logo == null && sgdbGameId != null) {
            val logos = sgdbExtras(SteamGridDb.logosUrl(sgdbGameId, sgdb!!.apiBase), sgdb).filter { it.mime != "image/jpeg" }
            logo = optional("SteamGridDB logo") { downloadFirst(logos.map { it.url }.take(MAX_CANDIDATES), Derivative.LOGO) }
        }
        return logo
    }

    /**
     * A logo-only look for a matched game whose art has none ([IngestPolicy.isLogoRetryDue]). It asks the same sources
     * as a full fetch (text and image lists only, no other picture is downloaded) and writes the logo beside the game's
     * art. A look that finds nothing, or fails, is counted in [MetadataEntity.attempts] so the next one waits longer.
     */
    private suspend fun refreshLogo(row: MetadataEntity, game: GameEntity, title: String, sgdb: SgdbAccess?) {
        val logo = try {
            val match = resolveMatch(game, title, sgdb, force = false)
            val collected = collect(match, title, sgdb)
            val gap = if (collected?.source == MetadataProviders.STEAM) steamGapFiller(game.id, title, match.igdbId) else null
            collected?.let { findLogo(it, gap, sgdb) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: DownloadsStopped) {
            throw e
        } catch (e: Exception) {
            countLogoLook(row.gameId)
            throw e
        }
        if (logo == null) {
            countLogoLook(row.gameId)
            return
        }
        val current = metadataDao.get(row.gameId)
            ?.takeIf { it.status == MetadataStatus.OK && it.logoUri == null && !it.artEvicted }
        if (current == null) {
            logo.recycle()
            return
        }
        val dir = MetadataMapping.artFiles(current).firstOrNull()?.parentFile?.takeIf { it.isDirectory }
            ?: File(gameDir(row.gameId), clock().toString(36))
        dir.mkdirs()
        val file = File(dir, "logo.webp")
        val bytes = ArtProcessor.writeWebp(ArtProcessor.fitTo(logo, Derivative.LOGO.width, Derivative.LOGO.height), file, true)
        logo.recycle()
        evictFor(row.gameId, bytes)
        metadataDao.upsert(current.copy(logoUri = Uri.fromFile(file).toString(), artBytes = current.artBytes + bytes, attempts = 0))
    }

    private suspend fun countLogoLook(gameId: String) {
        val current = metadataDao.get(gameId)?.takeIf { it.status == MetadataStatus.OK } ?: return
        metadataDao.upsert(current.copy(attempts = current.attempts + 1))
    }

    /**
     * The [pick]ed art Steam's app info lists for [c]'s Steam app, minus the URLs already [tried]; empty when the game
     * has no Steam app or the mirror has nothing (it never fails the ingest).
     */
    private suspend fun appInfoUrls(c: Collected, pick: (SteamLibraryArt) -> List<String>, tried: List<String>): List<String> {
        val appId = c.steamAppId ?: return emptyList()
        val art = steamAppInfo.art(appId) ?: return emptyList()
        val seen = tried.map { it.substringBefore('?') }.toSet()
        return SteamAppInfo.urls(appId, pick(art)).filterNot { it in seen }
    }

    /** The first URL that downloads and decodes. A 404/403 moves on to the next; anything else is a transient failure. */
    private suspend fun downloadFirst(urls: List<String>, target: Derivative): Bitmap? {
        for (url in urls) {
            val bytes = try {
                fetch(url, maxBytes = MetadataHttp.MAX_IMAGE_BYTES)
            } catch (_: HttpNotFoundException) {
                continue
            }
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) continue
            val size = ArtMath.decodeTarget(bounds.outWidth, bounds.outHeight, target)
            val bitmap = ArtProcessor.decode(bytes, size.width, size.height) ?: continue
            // a logo with no clear background would draw a box over the art: try the next one
            if (target == Derivative.LOGO && !ArtProcessor.isSeeThrough(bitmap)) {
                bitmap.recycle()
                continue
            }
            return bitmap
        }
        return null
    }

    private suspend fun evictFor(gameId: String, incomingBytes: Long) {
        val usage = metadataDao.artUsage().filter { it.gameId != gameId }
        val victims = ArtMath.evictionOrder(usage, storageCapBytes, incomingBytes, keep = setOf(gameId))
        for (victim in victims) {
            gameDir(victim).deleteRecursively()
            metadataDao.markArtEvicted(victim)
        }
    }

    private fun gameDir(gameId: String): File = File(artRoot, URLEncoder.encode(gameId, Charsets.UTF_8))

    private suspend fun fetch(url: String, headers: Map<String, String> = emptyMap(), maxBytes: Int = MetadataHttp.MAX_JSON_BYTES): ByteArray {
        awaitRunnable()
        checkAllowed()
        return http.get(url, headers, maxBytes)
    }

    private suspend fun fetchText(url: String, headers: Map<String, String> = emptyMap()): String =
        String(fetch(url, headers), Charsets.UTF_8)

    private suspend fun fetchTextOrNull(url: String, headers: Map<String, String> = emptyMap()): String? = try {
        fetchText(url, headers)
    } catch (_: HttpNotFoundException) {
        null
    }

    companion object {
        private const val MAX_SCREENSHOTS = 8
        private const val MAX_FULL_SCREENSHOTS = 8
        private const val MAX_TRAILER_POSTERS = 3
        private const val MAX_CANDIDATES = 3
        private const val MAX_IGDB_HEROES = 4
        private const val TAG = "LumenMetadata"
        private const val HERO_BLUR_RADIUS = 6
        private const val ICON_FRACTION = 0.55f
        private const val WIDE_FRACTION = 0.9f
        private val STEAM_LOGO_FILES = listOf("logo_2x.png", "logo.png")

        fun userAgent(context: Context): String {
            val version = try {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0)).versionName
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
            return "Lumen/${version ?: "dev"} (Android launcher)"
        }

        private fun lowPriorityDispatcher(): CoroutineDispatcher =
            Executors.newSingleThreadExecutor { task ->
                Thread({
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    task.run()
                }, "lumen-ingest").apply { isDaemon = true }
            }.asCoroutineDispatcher()
    }
}
