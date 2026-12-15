package dev.odinportal.lumen.core.romm

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import dev.odinportal.lumen.core.diagnostics.LumenLog
import dev.odinportal.lumen.core.library.DiscoveredGame
import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.core.library.SafLocation
import dev.odinportal.lumen.core.metadata.RomMGameInfo
import dev.odinportal.lumen.core.metadata.RomMMetadata
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** What Settings shows of the RomM server, and the download on the way. */
data class RomMState(
    val loaded: Boolean = false,
    val address: String? = null,
    val games: Int? = null,
    val error: String? = null,
    /** The game being downloaded and how far, 0..1 (null: none). */
    val downloading: String? = null,
    val progress: Float = 0f,
)

/** A game's file on the RomM server, to delete: its id there, its name and its size. */
data class RomMCopy(val romId: Int, val fileName: String, val sizeBytes: Long)

/**
 * A RomM server's games in the Emulators tab (players on Reddit, 2026-12-07): every ROM on a platform Lumen plays shows
 * as not installed; Install downloads its file into the ROMs folder's folder for its system, where the ROMs folder's own
 * scan takes it from then on (and the RomM entry gives way to it).
 */
class RomMLibrary(
    private val context: Context,
    private val store: RomMStore,
    private val clientFor: (RomMConfig) -> RomMClient = ::RomMClient,
    private val clock: () -> Long = System::currentTimeMillis,
) : RomMMetadata {
    private val mutable = MutableStateFlow(RomMState())
    val state: StateFlow<RomMState> = mutable.asStateFlow()
    private val lock = Mutex()
    private var config: RomMConfig? = null
    private var loaded = false

    /** Every ROM of the server on a platform Lumen plays, by "system|file name" (lower case) and by id: for metadata. */
    private class Index(val address: String, val byFile: Map<String, RomMRom>, val byId: Map<Int, RomMRom>, val bySwitchTitle: Map<String, RomMRom>, val builtAt: Long)

    @Volatile private var index: Index? = null
    private val indexLock = Mutex()

    /**
     * The server's games as it last listed them, by the address they came from: shown while it doesn't answer. Kept in
     * [listingFile] too, for a start with no network (airplane mode).
     */
    private class Listing(val address: String, val roms: List<Pair<dev.odinportal.lumen.core.library.EmuSystem, List<RomMRom>>>)

    private val listingLock = Mutex()
    private var listing: Listing? = null
    private var listingRead = false
    private val listingFile = java.io.File(context.filesDir, "romm_games.json")

    private suspend fun lastListing(): Listing? = listingLock.withLock {
        if (!listingRead) {
            listing = runCatching { readListing() }.getOrNull()
            listingRead = true
        }
        listing
    }

    private suspend fun keepListing(change: (Listing?) -> Listing?) {
        lastListing()
        listingLock.withLock {
            val next = change(listing)
            listing = next
            try {
                if (next == null) listingFile.delete() else writeListing(next)
            } catch (e: IOException) {
                // only a start with no network misses it
                LumenLog.w(TAG, "RomM's games not kept", e.message)
            }
        }
    }

    private fun readListing(): Listing? {
        if (!listingFile.exists()) return null
        val json = JSONObject(listingFile.readText())
        val systems = json.getJSONArray("systems")
        return Listing(
            json.getString("address"),
            (0 until systems.length()).map(systems::getJSONObject).mapNotNull { o ->
                val system = Emulation.system(o.getString("id")) ?: return@mapNotNull null
                val roms = o.getJSONArray("roms")
                system to (0 until roms.length()).map(roms::getJSONObject).map {
                    RomMRom(it.getInt("id"), it.getString("name"), it.getString("file"), it.getLong("size"), -1, it.getBoolean("multi"), null)
                }
            },
        )
    }

    /** What [entries] needs, no more. A new file takes the old one's place once written, so a stop midway leaves the old. */
    private fun writeListing(listing: Listing) {
        val systems = JSONArray()
        listing.roms.forEach { (system, roms) ->
            val list = JSONArray()
            roms.filter { !it.missing }.forEach {
                list.put(JSONObject().put("id", it.id).put("name", it.name).put("file", it.fileName).put("size", it.sizeBytes).put("multi", it.multipleFiles))
            }
            systems.put(JSONObject().put("id", system.id).put("roms", list))
        }
        val text = JSONObject().put("address", listing.address).put("systems", systems).toString()
        if (listingFile.exists() && listingFile.readText() == text) return
        val fresh = java.io.File(listingFile.path + ".new")
        fresh.writeText(text)
        java.nio.file.Files.move(fresh.toPath(), listingFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }

    private suspend fun current(): RomMConfig? = lock.withLock {
        if (!loaded) {
            config = runCatching { store.load() }.getOrNull()
            loaded = true
            mutable.update { it.copy(loaded = true, address = config?.address) }
        }
        config
    }

    /** Checks the server with the login and keeps it; null when it worked, else why not. */
    suspend fun connect(address: String, username: String, secret: String): String? = withContext(Dispatchers.IO) {
        val candidate = RomMConfig(address.trim().trimEnd('/'), username.trim(), secret)
        val platforms = try {
            clientFor(candidate).platforms()
        } catch (e: RomMException) {
            return@withContext e.message
        } catch (e: IOException) {
            return@withContext "The server didn't answer at ${candidate.address}."
        }
        lock.withLock {
            store.save(candidate)
            config = candidate
            loaded = true
        }
        val playable = platforms.filter { RomMApi.systemFor(it) != null }.sumOf { it.romCount }
        mutable.update { it.copy(loaded = true, address = candidate.address, games = playable, error = null) }
        null
    }

    suspend fun disconnect() {
        lock.withLock {
            store.save(null)
            config = null
            loaded = true
        }
        index = null
        withContext(Dispatchers.IO) { keepListing { null } }
        mutable.update { RomMState(loaded = true) }
    }

    /**
     * The server's games on platforms Lumen plays, except those whose file is already in the ROMs folder ([localFiles]:
     * file names, lower case, by system id). None without a server; when it doesn't answer, the ones it last listed
     * (none if it never did): a game deleted here while it was away vanished (user, 2026-12-15).
     */
    suspend fun discover(localFiles: Map<String, Set<String>>): List<DiscoveredGame> = withContext(Dispatchers.IO) {
        val cfg = current() ?: return@withContext emptyList()
        try {
            val all = serverRoms(cfg)
            index = indexOf(cfg.address, all)
            val listed = Listing(cfg.address, all)
            keepListing { listed }
            val games = entries(listed, localFiles)
            mutable.update { it.copy(games = games.size, error = null) }
            games
        } catch (e: IOException) {
            LumenLog.w(TAG, "RomM unreachable", e.message)
            mutable.update { it.copy(error = e.message) }
            known(localFiles).orEmpty()
        }
    }

    /** [discover] from the list the server last gave, without asking it; null before it gave one. */
    suspend fun known(localFiles: Map<String, Set<String>>): List<DiscoveredGame>? = withContext(Dispatchers.IO) {
        val cfg = current() ?: return@withContext null
        lastListing()?.takeIf { it.address == cfg.address }?.let { entries(it, localFiles) }
    }

    private fun entries(listing: Listing, localFiles: Map<String, Set<String>>): List<DiscoveredGame> {
        val key = serverKey(listing.address)
        return listing.roms.flatMap { (system, roms) ->
            roms
                .filter { !it.missing }
                .filter { it.fileName.lowercase() !in localFiles[system.id].orEmpty() }
                // a game of several files comes as RomM's zip, which only some emulators open: those that list zip
                .filter { !it.multipleFiles || "zip" in system.extensions }
                .map { RomMApi.entry(key, it, system, listing.address) }
        }
    }

    /** The server's ROMs on each platform Lumen plays (a platform without ROMs isn't asked for them). */
    private fun serverRoms(cfg: RomMConfig): List<Pair<dev.odinportal.lumen.core.library.EmuSystem, List<RomMRom>>> {
        val client = clientFor(cfg)
        return client.platforms().mapNotNull { platform ->
            val system = RomMApi.systemFor(platform) ?: return@mapNotNull null
            if (platform.romCount == 0) return@mapNotNull null
            system to client.roms(platform.id)
        }
    }

    private fun indexOf(address: String, all: List<Pair<dev.odinportal.lumen.core.library.EmuSystem, List<RomMRom>>>): Index {
        val byFile = HashMap<String, RomMRom>()
        val byId = HashMap<Int, RomMRom>()
        val bySwitchTitle = HashMap<String, RomMRom>()
        all.forEach { (system, roms) ->
            // a record whose file is gone still describes a ROM on this device, after the files that are there
            roms.sortedBy { it.missing }.forEach { rom ->
                Emulation.switchGameKey(system.id, rom.fileName)?.let { bySwitchTitle.putIfAbsent(it, rom) }
                byFile.putIfAbsent(fileKey(system.id, rom.fileName), rom)
                byId[rom.id] = rom
            }
        }
        return Index(address, byFile, byId, bySwitchTitle, clock())
    }

    /** The index, built again when it's older than [INDEX_TTL_MILLIS] or for another server; null without one. */
    private suspend fun freshIndex(): Index? {
        val cfg = current() ?: return null
        index?.takeIf { it.address == cfg.address && clock() - it.builtAt < INDEX_TTL_MILLIS }?.let { return it }
        return indexLock.withLock {
            index?.takeIf { it.address == cfg.address && clock() - it.builtAt < INDEX_TTL_MILLIS }
                ?: withContext(Dispatchers.IO) {
                    try {
                        indexOf(cfg.address, serverRoms(cfg)).also { index = it }
                    } catch (e: IOException) {
                        // unreachable (away from home): no RomM metadata for now, so no picture points at a server that
                        // doesn't answer (a game already matched keeps its art, and IGDB's game RomM named still works)
                        LumenLog.w(TAG, "RomM unreachable for metadata", e.message)
                        null
                    }
                }
        }
    }

    private fun fileKey(systemId: String, fileName: String): String = "$systemId|${fileName.lowercase()}"

    override suspend fun find(systemId: String, fileName: String): RomMGameInfo? {
        val idx = freshIndex() ?: return null
        return idx.byFile[fileKey(systemId, fileName)]?.let { info(idx.address, it) }
    }

    override suspend fun byId(romId: Int): RomMGameInfo? {
        val idx = freshIndex() ?: return null
        return idx.byId[romId]?.let { info(idx.address, it) }
    }

    override suspend fun bySwitchTitle(key: String): RomMGameInfo? {
        val idx = freshIndex() ?: return null
        return idx.bySwitchTitle[key]?.let { info(idx.address, it) }
    }

    override suspend fun address(): String? = current()?.address

    override fun owns(url: String): Boolean {
        val address = index?.address ?: config?.address ?: return false
        return url.startsWith(address.trimEnd('/') + "/assets/romm/resources/")
    }

    override suspend fun fetch(url: String, maxBytes: Int): ByteArray = withContext(Dispatchers.IO) {
        val cfg = current() ?: throw IOException("RomM isn't set up any more.")
        val prefix = cfg.address.trimEnd('/')
        if (!url.startsWith("$prefix/assets/romm/resources/")) throw IOException("Not a picture of this RomM server.")
        try {
            clientFor(cfg).resource(url.removePrefix(prefix), maxBytes)
        } catch (e: RomMException) {
            throw IOException(e.message)
        } catch (e: IllegalArgumentException) {
            throw IOException("The picture's address isn't valid.", e)
        }
    }

    private fun info(address: String, rom: RomMRom) = RomMGameInfo(
        romId = rom.id,
        name = rom.name,
        igdbId = rom.igdbId,
        sgdbId = rom.sgdbId,
        summary = rom.summary,
        genres = rom.genres,
        developer = rom.developer,
        publisher = rom.publisher,
        releaseDate = rom.releaseMillis?.let(RomMMetadata::formatDate),
        coverUrl = rom.coverPath?.let { RomMMetadata.absolute(address, it) },
        screenshotUrls = rom.screenshotPaths.map { RomMMetadata.absolute(address, it) },
    )

    /**
     * Downloads [title] (RomM [romId], file [fileName], [systemId]) into the ROMs folder [romsTree]: into its folder for
     * the system (made when there is none), as a partial file renamed when complete. Null when it's there, else why not.
     * Cancelled, it stops at the next block read and the partial file goes.
     */
    suspend fun download(romId: Int, fileName: String, sizeBytes: Long, systemId: String, title: String, romsTree: String?): String? =
        withContext(Dispatchers.IO) {
            val cfg = current() ?: return@withContext "Set up your RomM server in Game sources first."
            val tree = romsTree?.let(Uri::parse) ?: return@withContext "Choose a ROMs folder in Game sources first: games from RomM are saved there."
            val system = Emulation.system(systemId) ?: return@withContext "Lumen doesn't play $systemId games."
            val resolver = context.contentResolver
            val treeUri = SafLocation.grantUri(tree)
            val rootId = SafLocation.documentId(tree)
            val partialName = "$fileName.part"
            var partial: Uri? = null
            val job = currentCoroutineContext()[Job]
            mutable.update { it.copy(downloading = title, progress = 0f) }
            try {
                val folderId = childFolder(treeUri, rootId, system.folders.first())
                    ?: return@withContext "Lumen can't save in your ROMs folder. Choose it again in Game sources."
                val folderUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, folderId)
                // a partial file left by a download that stopped goes first
                findChild(treeUri, folderId, partialName)?.let { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(treeUri, it)) }
                val created = DocumentsContract.createDocument(resolver, folderUri, "application/octet-stream", partialName)
                    ?: return@withContext "Lumen can't save in your ROMs folder. Choose it again in Game sources."
                partial = created
                val rom = RomMRom(romId, title, fileName, sizeBytes, -1, false, null)
                clientFor(cfg).download(rom) { body, length ->
                    val total = if (length > 0) length else sizeBytes
                    resolver.openOutputStream(created, "w")?.use { out ->
                        val buffer = ByteArray(256 * 1024)
                        var done = 0L
                        var shown = -1
                        while (true) {
                            val n = body.read(buffer)
                            if (n < 0) break
                            job?.ensureActive()
                            out.write(buffer, 0, n)
                            done += n
                            if (total > 0) {
                                val percent = (done * 100 / total).toInt()
                                if (percent != shown) {
                                    shown = percent
                                    mutable.update { it.copy(progress = (done.toFloat() / total).coerceIn(0f, 1f)) }
                                }
                            }
                        }
                        if (length > 0 && done < length) throw IOException("The download stopped before the end.")
                    } ?: throw IOException("Lumen can't write in your ROMs folder.")
                }
                findChild(treeUri, folderId, fileName)?.let { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(treeUri, it)) }
                DocumentsContract.renameDocument(resolver, created, fileName)
                partial = null
                null
            } catch (e: SecurityException) {
                "Lumen can't save in your ROMs folder. Choose it again in Game sources."
            } catch (e: IOException) {
                e.message ?: "The download stopped."
            } finally {
                partial?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
                mutable.update { it.copy(downloading = null, progress = 0f) }
            }
        }

    /**
     * The server's file of a library game ([launchExtras]): its own for a game listed from the server, else the one with the
     * same name on the same system, else a Switch game's by its title ID. Null when the server has none or doesn't answer.
     */
    suspend fun copyOf(launchExtras: Map<String, String>): RomMCopy? {
        val system = launchExtras[Emulation.EXTRA_SYSTEM] ?: return null
        val idx = freshIndex() ?: return null
        val rom = launchExtras[RomMApi.EXTRA_ROM_ID]?.let { id -> id.toIntOrNull()?.let(idx.byId::get) ?: return null }
            ?: Emulation.fileNameOf(launchExtras[Emulation.EXTRA_DOCUMENT_ID])?.let { idx.byFile[fileKey(system, it)] }?.takeIf { !it.missing }
            ?: Emulation.switchGameKey(launchExtras)?.let(idx.bySwitchTitle::get)
        return rom?.takeIf { !it.missing }?.let { RomMCopy(it.id, it.fileName, it.sizeBytes) }
    }

    /**
     * Deletes [copy] from the server for good, file and all; null when it's gone, else why not. The server is asked first
     * whether that id still is that file, so a list read earlier never deletes another one.
     */
    suspend fun delete(copy: RomMCopy): String? = withContext(Dispatchers.IO) {
        val cfg = current() ?: return@withContext "RomM isn't set up any more."
        try {
            val client = clientFor(cfg)
            if (client.rom(copy.romId).fileName != copy.fileName) return@withContext "The game changed on the server. Try again."
            client.delete(copy.romId)
            keepListing { last -> last?.let { old -> Listing(old.address, old.roms.map { (system, roms) -> system to roms.filter { it.id != copy.romId } }) } }
            null
        } catch (e: IOException) {
            e.message ?: "The server didn't answer."
        } finally {
            // read again next time, also after a try that may have got through
            index = null
        }
    }

    private fun childFolder(treeUri: Uri, parentId: String, name: String): String? {
        findChild(treeUri, parentId, name, folder = true)?.let { return it }
        val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId)
        val made = DocumentsContract.createDocument(context.contentResolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, name) ?: return null
        return DocumentsContract.getDocumentId(made)
    }

    private fun findChild(treeUri: Uri, parentId: String, name: String, folder: Boolean = false): String? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        context.contentResolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val isFolder = c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR
                if (c.getString(1).equals(name, ignoreCase = true) && isFolder == folder) return c.getString(0)
            }
        }
        return null
    }

    private fun serverKey(address: String): String =
        MessageDigest.getInstance("SHA-256").digest(address.lowercase().toByteArray()).take(4).joinToString("") { "%02x".format(it) }

    private companion object {
        const val TAG = "LumenRomM"
        /** How long the server's game list serves metadata before it is read again (a library scan asks for every ROM). */
        const val INDEX_TTL_MILLIS = 10 * 60 * 1000L
    }
}
