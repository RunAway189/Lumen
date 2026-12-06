package dev.odinportal.lumen.core.pchost

import dev.odinportal.lumen.core.library.DiscoveredGame
import dev.odinportal.lumen.core.steam.OwnedSteamGame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/** A Sunshine or Apollo host found on the network (mDNS `_nvstream._tcp`). */
data class FoundHost(val name: String, val address: HostAddress)

data class PcHostSummary(val name: String, val address: String, val uuid: String, val autoAddSteam: Boolean)

/** Adding Steam games to the host: [done] of [total] tried, [added] of them added. */
data class SteamAddState(val done: Int, val total: Int, val added: Int, val running: Boolean, val error: String? = null)

data class PcHostState(
    /** False until the stored host was read. */
    val loaded: Boolean = false,
    val host: PcHostSummary? = null,
    /** Null: not checked yet. */
    val reachable: Boolean? = null,
    /** Games imported in the last sync (utility apps left out). */
    val games: Int? = null,
    val syncing: Boolean = false,
    val error: String? = null,
    val certificateChanged: Boolean = false,
    val steam: SteamAddState? = null,
)

/** PC streaming (Sunshine, Apollo): the host's games in the library, launched through Moonlight. */
interface PcHosts {
    val state: StateFlow<PcHostState>
    val found: StateFlow<List<FoundHost>>

    fun startDiscovery()
    fun stopDiscovery()

    /** Checks the host and its login, trusts its certificate and imports its games. Null on success, else why not. */
    suspend fun connect(address: HostAddress, username: String, password: String): String?
    fun setAutoAddSteam(on: Boolean)
    fun syncNow()
    fun forget()

    /** Lumen in front or not: the host is checked on resume and every minute while it is, never otherwise. */
    fun onVisible(visible: Boolean)
}

object NoPcHosts : PcHosts {
    override val state: StateFlow<PcHostState> = MutableStateFlow(PcHostState(loaded = true))
    override val found: StateFlow<List<FoundHost>> = MutableStateFlow(emptyList())
    override fun startDiscovery() = Unit
    override fun stopDiscovery() = Unit
    override suspend fun connect(address: HostAddress, username: String, password: String): String? = "Not available"
    override fun setAutoAddSteam(on: Boolean) = Unit
    override fun syncNow() = Unit
    override fun forget() = Unit
    override fun onVisible(visible: Boolean) = Unit
}

/** Where the host's games go: the library ([dev.odinportal.lumen.core.library.AndroidLibraryRepository]). */
interface HostLibrary {
    val moonlightInstalled: Boolean

    /** Runs [block] while no library refresh runs. */
    suspend fun <T> locked(block: suspend () -> T): T

    /**
     * The host's apps now: new ones are added ([hideIfNew] ones hidden), gone ones leave the library and keep their
     * history. Pins and hand-added apps are never touched.
     */
    suspend fun applyHostApps(hostUuid: String, games: List<DiscoveredGame>, hideIfNew: Set<String>)

    /** The host was forgotten: its imported games leave the library (history kept). */
    suspend fun forgetHost(hostUuid: String)

    fun setOfflineHosts(hostUuids: Set<String>)
}

/** Stored host, an interface so tests keep it in memory. */
interface PcHostConfigStore {
    suspend fun load(): PcHostConfig?
    suspend fun save(config: PcHostConfig)
    suspend fun clear()
}

/** Finds hosts on the network. */
interface HostDiscovery {
    val hosts: StateFlow<List<FoundHost>>
    fun start()
    fun stop()
}

class PcHostManager(
    private val store: PcHostConfigStore,
    private val http: HostHttp,
    private val library: HostLibrary,
    private val ownedSteamGames: suspend () -> List<OwnedSteamGame>?,
    private val scope: CoroutineScope,
    private val discovery: HostDiscovery? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    /** The pause between two adds ([ADD_PAUSE_MS]). */
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) : PcHosts {
    private val mutable = MutableStateFlow(PcHostState())
    override val state: StateFlow<PcHostState> = mutable.asStateFlow()
    override val found: StateFlow<List<FoundHost>> = discovery?.hosts ?: MutableStateFlow(emptyList())

    private val configLock = Mutex()
    private var config: PcHostConfig? = null
    private var loaded = false
    private var lastSyncAt = Long.MIN_VALUE / 2
    @Volatile private var visible = false
    private var pollJob: Job? = null
    private var steamJob: Job? = null

    override fun startDiscovery() {
        discovery?.start()
    }

    override fun stopDiscovery() {
        discovery?.stop()
    }

    private suspend fun current(): PcHostConfig? = configLock.withLock {
        if (!loaded) {
            config = try {
                store.load()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            loaded = true
            publish()
        }
        config
    }

    private fun publish() {
        val cfg = config
        mutable.update {
            it.copy(
                loaded = true,
                host = cfg?.let { c -> PcHostSummary(c.hostName, c.address.text, c.hostUuid, c.autoAddSteam) },
            )
        }
    }

    private suspend fun saveConfig(cfg: PcHostConfig?) {
        configLock.withLock {
            if (cfg == null) store.clear() else store.save(cfg)
            config = cfg
            loaded = true
            publish()
        }
    }

    // off the caller's (main) thread: the Keystore and DataStore work isn't for it
    override suspend fun connect(address: HostAddress, username: String, password: String): String? = withContext(Dispatchers.Default) {
        connectHere(address, username, password)
    }

    private suspend fun connectHere(address: HostAddress, username: String, password: String): String? {
        val info = ping(address) ?: return "No Sunshine or Apollo PC answered at ${address.text}."
        val pin = CertPin(null)
        val client = HostClient(http, address, username, password, pin)
        val apps = try {
            client.apps()
        } catch (e: PcHostException) {
            return e.message
        }
        val fingerprint = pin.seen ?: return "The PC's certificate couldn't be read."
        val previous = current()
        if (previous != null && previous.hostUuid != info.uniqueId) library.locked { library.forgetHost(previous.hostUuid) }
        val same = previous?.takeIf { it.hostUuid == info.uniqueId }
        val cfg = PcHostConfig(
            address = address,
            hostUuid = info.uniqueId,
            hostName = apps.hostName ?: info.hostName,
            username = username,
            password = password,
            certFingerprint = fingerprint,
            // on for a new PC (user, 2026-12-06): a host with only Desktop and Sleep fills with the player's Steam games
            autoAddSteam = same?.autoAddSteam ?: true,
            addedSteamIds = same?.addedSteamIds.orEmpty(),
            lastSteamAddAtMillis = same?.lastSteamAddAtMillis ?: 0L,
        )
        saveConfig(cfg)
        mutable.update { it.copy(reachable = true, error = null, certificateChanged = false) }
        library.setOfflineHosts(emptySet())
        library.locked { apply(cfg, apps.apps) }
        lastSyncAt = clock()
        if (cfg.autoAddSteam && clock() - cfg.lastSteamAddAtMillis >= STEAM_EVERY_MS) startSteamAdd()
        return null
    }

    override fun setAutoAddSteam(on: Boolean) {
        scope.launch {
            val cfg = current() ?: return@launch
            saveConfig(cfg.copy(autoAddSteam = on))
            if (on) startSteamAdd() else mutable.update { it.copy(steam = null) }
        }
    }

    override fun syncNow() {
        scope.launch { library.locked { syncLocked(force = true) } }
    }

    override fun forget() {
        scope.launch {
            steamJob?.cancel()
            val cfg = current() ?: return@launch
            saveConfig(null)
            library.setOfflineHosts(emptySet())
            library.locked { library.forgetHost(cfg.hostUuid) }
            mutable.value = PcHostState(loaded = true)
        }
    }

    override fun onVisible(visible: Boolean) {
        this.visible = visible
        pollJob?.cancel()
        pollJob = null
        if (!visible) return
        pollJob = scope.launch {
            while (isActive) {
                poll()
                delay(POLL_EVERY_MS)
            }
        }
    }

    /** Checks the host is up; one that just came back is synced. */
    internal suspend fun poll() {
        val cfg = current() ?: return
        val wasReachable = mutable.value.reachable
        val reachable = isUp(cfg)
        if (reachable && wasReachable == false) library.locked { syncLocked(force = true) }
    }

    private suspend fun isUp(cfg: PcHostConfig): Boolean {
        // another machine at the address isn't the PC
        val up = ping(cfg.address)?.uniqueId.equals(cfg.hostUuid, ignoreCase = true)
        mutable.update { it.copy(reachable = up) }
        library.setOfflineHosts(if (up) emptySet() else setOf(cfg.hostUuid))
        return up
    }

    private suspend fun ping(address: HostAddress): ServerInfo? = try {
        PcHostApi.parseServerInfo(http.serverInfo(address))
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: SecurityException) {
        null
    }

    /**
     * Library refresh (Lumen's start, coming back to Lumen, Game sources): imports the host's apps, at most every
     * [SYNC_EVERY_MS] unless [force]d, only while Lumen is in front and the host answers. Called with the library lock held.
     */
    suspend fun syncLocked(force: Boolean = false) {
        val cfg = current() ?: return
        if (!force && (!visible || clock() - lastSyncAt < SYNC_EVERY_MS)) return
        if (!isUp(cfg)) return
        mutable.update { it.copy(syncing = true) }
        try {
            val apps = HostClient(http, cfg.address, cfg.username, cfg.password, CertPin(cfg.certFingerprint)).apps()
            apply(cfg, apps.apps)
            lastSyncAt = clock()
            mutable.update { it.copy(error = null, certificateChanged = false) }
            if (cfg.autoAddSteam && clock() - cfg.lastSteamAddAtMillis >= STEAM_EVERY_MS) startSteamAdd()
        } catch (e: PcHostException) {
            mutable.update { it.copy(error = e.message, certificateChanged = e.kind == PcHostException.Kind.CERTIFICATE_CHANGED) }
        } finally {
            mutable.update { it.copy(syncing = false) }
        }
    }

    private suspend fun apply(cfg: PcHostConfig, apps: List<HostApp>) {
        val games = apps.map { PcHostApi.game(cfg.hostUuid, cfg.hostName, it) }.distinctBy { it.id }
        val utility = apps.filter(HostAppRules::isUtility).map { PcHostApi.game(cfg.hostUuid, cfg.hostName, it).id }.toSet()
        if (library.moonlightInstalled) library.applyHostApps(cfg.hostUuid, games, utility)
        mutable.update { it.copy(games = games.count { game -> game.id !in utility }) }
    }

    /**
     * Steam has sent the owned games (a sign-in, or Lumen starting signed in): adds them to the host now when that is on
     * and the last try failed (signed out then) or never ran, instead of waiting for the next daily try.
     */
    fun onSteamGamesReady() {
        scope.launch {
            val cfg = current() ?: return@launch
            if (cfg.autoAddSteam && (mutable.value.steam?.error != null || cfg.lastSteamAddAtMillis == 0L)) startSteamAdd()
        }
    }

    private fun startSteamAdd() {
        if (steamJob?.isActive == true) return
        steamJob = scope.launch { addSteamGames() }
    }

    /** Adds the player's missing Steam games to the host, one at a time with a pause between, then imports them. */
    internal suspend fun addSteamGames() {
        val cfg = current() ?: return
        val owned = ownedSteamGames()
        if (owned == null) {
            mutable.update { it.copy(steam = SteamAddState(0, 0, 0, running = false, error = "Sign in to Steam in Settings first.")) }
            return
        }
        val client = HostClient(http, cfg.address, cfg.username, cfg.password, CertPin(cfg.certFingerprint))
        val added = mutableSetOf<Int>()
        var error: String? = null
        var total = 0
        try {
            val plan = SteamToHost.plan(owned, client.apps().apps, cfg.addedSteamIds)
            total = plan.size
            mutable.update { it.copy(steam = SteamAddState(0, total, 0, running = total > 0)) }
            for ((i, game) in plan.withIndex()) {
                if (config?.autoAddSteam != true) break
                client.addApp(SteamToHost.body(game))
                added += game.appId
                mutable.update { it.copy(steam = SteamAddState(i + 1, total, added.size, running = i + 1 < total)) }
                if (i + 1 < total) sleep(ADD_PAUSE_MS)
            }
        } catch (e: PcHostException) {
            error = e.message
        } finally {
            val latest = current()
            if (latest != null && latest.hostUuid == cfg.hostUuid) {
                saveConfig(latest.copy(addedSteamIds = latest.addedSteamIds + added, lastSteamAddAtMillis = if (error == null) clock() else latest.lastSteamAddAtMillis))
            }
            mutable.update { it.copy(steam = SteamAddState(it.steam?.done ?: 0, total, added.size, running = false, error = error)) }
        }
        if (added.isNotEmpty()) library.locked { syncLocked(force = true) }
    }

    companion object {
        const val POLL_EVERY_MS = 60_000L
        const val SYNC_EVERY_MS = 5 * 60_000L
        const val STEAM_EVERY_MS = 24 * 60 * 60_000L

        /** Each add rewrites the host's app file: one every [ADD_PAUSE_MS]. */
        const val ADD_PAUSE_MS = 400L
    }
}
