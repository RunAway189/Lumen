package dev.odinportal.lumen.core.library

import android.content.Intent
import android.provider.DocumentsContract
import dev.odinportal.lumen.core.db.LumenDatabase
import dev.odinportal.lumen.core.db.SessionEntity
import dev.odinportal.lumen.core.settings.DataStoreUiSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidLibraryRepositoryTest {
    private lateinit var db: LumenDatabase
    private lateinit var scope: CoroutineScope
    private val native = FakeSource(GameSource.ANDROID_NATIVE)
    private val gameNative = FakeSource(GameSource.GAMENATIVE)

    @Before
    fun setUp() {
        db = LumenDatabase.createInMemory(RuntimeEnvironment.getApplication())
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test
    fun refreshMergesAllSourcesSortedByLastPlayedThenTitle() = runBlocking {
        native.games = listOf(discovered("android:b", "Beta"), discovered("android:a", "alpha"))
        gameNative.games = listOf(discovered("gamenative:STEAM:1", "Gamma", GameSource.GAMENATIVE))
        val repo = repository()
        db.sessionDao().insert(SessionEntity(0, "gamenative:STEAM:1", "app.gamenative", 1_000, 61_000, "GAMENATIVE", null))

        repo.refresh()

        val games = repo.games.awaitSize(3)
        assertEquals(listOf("Gamma", "alpha", "Beta"), games.map { it.title })
        assertEquals(60_000L, games.first().totalPlayMillis)
        assertEquals(1_000L, games.first().lastPlayedAtMillis)
    }

    /** QA 2026-12-05: AION 2 showed Today in DroidDeck but Never in All, which keeps GameNative's copy. */
    @Test
    fun aSteamGamesTwoCopiesShareTheirHistory() = runBlocking {
        val droidDeck = FakeSource(GameSource.DROIDDECK)
        gameNative.games = listOf(discovered("gamenative:STEAM:620", "Portal 2", GameSource.GAMENATIVE), discovered("gamenative:STEAM:730", "CS2", GameSource.GAMENATIVE))
        droidDeck.games = listOf(discovered("droiddeck:STEAM:620", "Portal 2", GameSource.DROIDDECK))
        val repo = repository(listOf(native, gameNative, droidDeck))
        db.sessionDao().insert(SessionEntity(0, "gamenative:STEAM:620", "app.gamenative", 1_000, 61_000, "GAMENATIVE", null))
        db.sessionDao().insert(SessionEntity(0, "droiddeck:STEAM:620", "app.droiddeck", 100_000, 130_000, "DROIDDECK", null))

        repo.refresh()

        val games = repo.games.awaitSize(3)
        for (id in listOf("gamenative:STEAM:620", "droiddeck:STEAM:620")) {
            val copy = games.first { it.id == id }
            assertEquals(id, 90_000L, copy.totalPlayMillis)
            assertEquals(id, 100_000L, copy.lastPlayedAtMillis)
        }
        val other = games.first { it.id == "gamenative:STEAM:730" }
        assertEquals(0L, other.totalPlayMillis)
        assertNull(other.lastPlayedAtMillis)
    }

    @Test
    fun uninstalledGameDisappearsButKeepsItsOverrides() = runBlocking {
        native.games = listOf(discovered("android:a", "Alpha"), discovered("android:b", "Beta"))
        val repo = repository()
        repo.refresh()
        repo.games.awaitSize(2)
        repo.setFavourite("android:a", true)

        native.games = listOf(discovered("android:b", "Beta"))
        repo.refresh()
        assertEquals(listOf("Beta"), repo.games.awaitSize(1).map { it.title })

        native.games = listOf(discovered("android:a", "Alpha"), discovered("android:b", "Beta"))
        repo.refresh()
        val alpha = repo.games.awaitSize(2).first { it.id == "android:a" }
        assertTrue(alpha.isFavourite)
    }

    @Test
    fun hiddenGamesMoveToHiddenList() = runBlocking {
        native.games = listOf(discovered("android:a", "Alpha"), discovered("android:b", "Beta"))
        val repo = repository()
        repo.refresh()
        repo.games.awaitSize(2)

        repo.setHidden("android:a", true)

        assertEquals(listOf("android:b"), repo.games.awaitSize(1).map { it.id })
        assertEquals(listOf("android:a"), repo.hiddenGames.awaitSize(1).map { it.id })
        assertNotNull(repo.game("android:a"))
    }

    @Test
    fun customTitleReplacesDiscoveredTitleUntilCleared() = runBlocking {
        native.games = listOf(discovered("android:a", "Alpha"))
        val repo = repository()
        repo.refresh()
        repo.games.awaitSize(1)

        repo.setCustomTitle("android:a", "My Game")
        assertEquals("My Game", repo.games.first { it.firstOrNull()?.title == "My Game" }.single().title)

        repo.setCustomTitle("android:a", "  ")
        assertEquals("Alpha", repo.games.first { it.firstOrNull()?.title == "Alpha" }.single().title)
    }

    @Test
    fun failingSourceIsReportedAndItsGamesAreKept() = runBlocking {
        native.games = listOf(discovered("android:a", "Alpha"))
        gameNative.games = listOf(discovered("gamenative:STEAM:1", "Gamma", GameSource.GAMENATIVE))
        val repo = repository()
        repo.refresh()
        repo.games.awaitSize(2)

        gameNative.failure = IllegalStateException("Lumen lost access to the GameNative Frontend Sync folder.")
        repo.refresh()

        val report = repo.lastRefresh.value!!
        assertEquals(listOf(GameSource.GAMENATIVE), report.failures.map { it.source })
        assertEquals("Lumen lost access to the GameNative Frontend Sync folder.", report.failures.single().error)
        assertEquals(2, repo.games.value.size)
    }

    /** A folder that reads but holds the wrong files (DroidDeck's one folder down) is reported, not a failure. */
    @Test
    fun aSourcesFolderProblemIsReportedBesideItsGames() = runBlocking {
        val droidDeck = FakeSource(GameSource.DROIDDECK)
        droidDeck.folderProblem = "DroidDeck's game files are in the droiddeck folder inside this one. Choose that folder."
        val repo = repository(listOf(native, droidDeck))
        repo.refresh()

        val result = repo.lastRefresh.value!!.results.single { it.source == GameSource.DROIDDECK }
        assertNull(result.error)
        assertEquals(droidDeck.folderProblem, result.folderProblem)

        droidDeck.folderProblem = null
        repo.refresh()
        assertNull(repo.lastRefresh.value!!.results.single { it.source == GameSource.DROIDDECK }.folderProblem)
    }

    @Test
    fun manualMoonlightAppIsValidatedAndRemovable() = runBlocking {
        val repo = repository()

        val id = repo.addMoonlightApp("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0", "Desk PC", "7", "Desktop", hdr = false)
        val stored = db.gameDao().get(id)!!
        assertEquals("7", stored.launchExtras["AppId"])
        assertTrue(stored.manual)

        val rejected = runCatching { repo.addMoonlightApp("uuid", "Desk PC", "seven", "Desktop", hdr = false) }
        assertTrue(rejected.exceptionOrNull() is IllegalArgumentException)

        repo.setRemoved(id, true)
        assertTrue("removing keeps the row", db.gameDao().get(id)!!.removed)

        // pinned again: back in the library
        repo.addMoonlightApp("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0", "Desk PC", "7", "Desktop", hdr = false)
        assertEquals(false, db.gameDao().get(id)!!.removed)
    }

    @Test
    fun aRemovedGameStaysOutAcrossRescansKeepsItsDataAndCanBeRestored() = runBlocking {
        native.games = listOf(discovered("android:a", "Alpha"), discovered("android:b", "Beta"))
        val repo = repository()
        repo.refresh()
        repo.games.awaitSize(2)
        repo.setFavourite("android:a", true)
        repo.setCustomTitle("android:a", "Mine")
        db.sessionDao().insert(SessionEntity(0, "android:a", "pkg.android:a", 1_000, 61_000, "ANDROID_NATIVE", null))

        repo.setRemoved("android:a", true)
        assertEquals(listOf("android:b"), repo.games.awaitSize(1).map { it.id })
        assertTrue("a removed game is not a hidden one", repo.hiddenGames.value.isEmpty())
        assertEquals(listOf("android:a"), repo.removedGames.awaitSize(1).map { it.id })

        // the source still reports it: a rescan doesn't bring it back
        repo.refresh()
        assertEquals(listOf("android:b"), repo.games.awaitSize(1).map { it.id })
        val stored = db.gameDao().get("android:a")!!
        assertTrue(stored.removed)
        assertTrue(stored.favourite)
        assertEquals("Mine", stored.customTitle)
        assertEquals(1, db.sessionDao().sessionsFor("android:a").size)

        repo.setRemoved("android:a", false)
        val back = repo.games.awaitSize(2).single { it.id == "android:a" }
        assertTrue(back.isFavourite)
        assertEquals("Mine", back.title)
        assertEquals(60_000L, back.totalPlayMillis)
        assertTrue(repo.removedGames.awaitSize(0).isEmpty())
    }

    @Test
    fun manualMoonlightAppKeepsOverridesAndSurvivesRediscovery() = runBlocking {
        val hostUuid = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"
        val moonlight = FakeSource(GameSource.MOONLIGHT)
        moonlight.games = listOf(MoonlightSource.entry(hostUuid, "Desk PC", "7", "Desktop", hdr = false))
        val repo = repository(listOf(moonlight))
        repo.refresh()
        val id = repo.games.awaitSize(1).single().id
        repo.setFavourite(id, true)

        repo.addMoonlightApp(hostUuid, "Desk PC", "7", "Desktop", hdr = true)
        repo.refresh()

        val stored = db.gameDao().get(id)!!
        assertTrue(stored.manual)
        assertTrue(stored.favourite)
        assertEquals("true", stored.launchExtras["HDR"])
    }

    @Test
    fun refreshLoopKeepsRunningAfterARefreshFails() = runBlocking {
        val flaky = FakeSource(GameSource.ANDROID_NATIVE)
        flaky.games = listOf(discovered("android:a", "Alpha"))
        flaky.providerFailure = IllegalStateException("package manager died")
        val repo = repository(listOf(flaky))

        repo.requestRefresh()
        val failed = withTimeout(5_000) { repo.lastRefresh.first { it != null } }!!
        assertEquals("package manager died", failed.error)

        flaky.providerFailure = null
        repo.requestRefresh()
        val recovered = withTimeout(5_000) { repo.lastRefresh.first { it != null && it.error == null } }!!
        assertEquals(1, recovered.results.single().gameCount)
        assertEquals(listOf("Alpha"), repo.games.awaitSize(1).map { it.title })
    }

    /**
     * Regression (user's Odin, 2026-12-05): Lumen/gamenative was granted, but its setting was gone after a restore, so
     * Settings said "Not set" while Android still held the grant. The held grant is taken back on the next refresh, once:
     * a folder the player clears later stays cleared.
     */
    @Test
    fun aHeldGrantWhoseSettingWasLostIsTakenBackOnce() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val settings = DataStoreUiSettingsRepository(app)
        settings.setLibraryTreeUri(null)
        settings.setGameNativeTreeUri(null)
        settings.setDroidDeckTreeUri(null)
        settings.setRomsTreeUri(null)
        settings.setHeldGrantsAdopted(false)
        val tree = DocumentsContract.buildTreeDocumentUri(SafLocation.EXTERNAL_STORAGE_AUTHORITY, "primary:Lumen/gamenative")
        app.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            val repo = repository()
            repo.refresh()
            assertEquals(tree.toString(), settings.currentAppPreferences().gameNativeTreeUri)
            assertTrue(repo.hasAccess(tree.toString()))

            settings.setGameNativeTreeUri(null)
            repo.refresh()
            assertNull(settings.currentAppPreferences().gameNativeTreeUri)
        } finally {
            app.contentResolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            settings.setGameNativeTreeUri(null)
        }
    }

    /** A change in what Lumen knows GameNative installed rescans GameNative only (it may happen with a game in front). */
    @Test
    fun refreshGameNativeTouchesNoOtherSource() = runBlocking {
        native.games = listOf(discovered("android:a", "Alpha"))
        val repo = repository()
        repo.refresh()
        repo.games.awaitSize(1)
        native.games = listOf(discovered("android:a", "Alpha"), discovered("android:b", "Beta"))
        gameNative.games = listOf(discovered("gamenative:STEAM:620", "Portal 2", GameSource.GAMENATIVE).copy(installState = InstallState.INSTALLED))

        repo.refreshGameNative()

        val games = repo.games.awaitSize(2)
        assertEquals(setOf("Alpha", "Portal 2"), games.map { it.title }.toSet())
    }

    /** Reddit, 2.0.0: more than one ROM folder. Each added folder is kept with its grant; removing it gives the grant back. */
    @Test
    fun moreRomsFoldersAreReadBesideTheRomsFolderAndRemovedWithTheirGrant() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val settings = DataStoreUiSettingsRepository(app)
        val roms = DocumentsContract.buildTreeDocumentUri(SafLocation.EXTERNAL_STORAGE_AUTHORITY, "primary:ROMs")
        val switch = DocumentsContract.buildTreeDocumentUri(SafLocation.EXTERNAL_STORAGE_AUTHORITY, "primary:Games/Switch")
        settings.setRomsTreeUri(roms.toString())
        try {
            val repo = repository()
            repo.addRomsFolder(switch)
            // the ROMs folder itself isn't read twice
            repo.addRomsFolder(roms)
            assertEquals(listOf(switch.toString()), settings.currentAppPreferences().extraRomsTreeUris)
            assertEquals(listOf(roms.toString(), switch.toString()), settings.currentAppPreferences().romsTreeUris)
            assertTrue(repo.hasAccess(switch.toString()))

            repo.removeRomsFolder(switch.toString())
            assertEquals(emptyList<String>(), settings.currentAppPreferences().extraRomsTreeUris)
            assertFalse(app.contentResolver.persistedUriPermissions.any { it.uri == switch })
            assertTrue("the ROMs folder keeps its grant", repo.hasAccess(roms.toString()))
        } finally {
            app.contentResolver.persistedUriPermissions.toList().forEach { app.contentResolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            settings.setRomsTreeUri(null)
            settings.updateExtraRomsTreeUris { emptyList() }
        }
    }

    /** User, 2026-12-14: compiling a Switch game and deleting its dump is the same game: nothing the player did is lost. */
    @Test
    fun aSwitchGameKeepsItsHistoryAndFavouriteWhenItsFileChanges() = runBlocking {
        val roms = FakeSource(GameSource.EMULATION)
        fun game(id: String, documentId: String) = discovered(id, "Mario Kart 8", GameSource.EMULATION)
            .copy(launchExtras = mapOf(Emulation.EXTRA_SYSTEM to "switch", Emulation.EXTRA_DOCUMENT_ID to documentId))
        val dump = game("rom:dump", "card:ROMs/switch/Mario Kart 8 [0100152000022000].nsp")
        val compiled = game("rom:compiled", "card:Peanuts Native/0100152000022000/Mario Kart 8.nup")
        val other = game("rom:other", "card:ROMs/switch/Other [0100000000010000].nsp")
        roms.games = listOf(dump, other)
        val repo = repository(listOf(roms))
        repo.refresh()
        repo.setFavourite("rom:dump", true)
        repo.setCustomTitle("rom:dump", "MK8")
        db.sessionDao().insert(SessionEntity(0, "rom:dump", "pkg", 1_000, 61_000, "EMULATION", null))

        roms.games = listOf(compiled, other)
        repo.refresh()

        fun List<GameEntry>.has(id: String) = any { it.id == id && it.totalPlayMillis == 60_000L && it.isFavourite && it.title == "MK8" }
        val games = withTimeout(5_000) { repo.games.first { it.has("rom:compiled") } }
        assertEquals(0L, games.first { it.id == "rom:other" }.totalPlayMillis)
        assertFalse(games.first { it.id == "rom:other" }.isFavourite)

        // the compiled game deleted and the dump back: it all goes back with it
        roms.games = listOf(dump, other)
        repo.refresh()
        withTimeout(5_000) { repo.games.first { it.has("rom:dump") } }
        Unit
    }

    /** Delete takes the sheet's tracks with it, nothing of another game, and nothing at all without write access (user, 2026-12-14). */
    @Test
    fun aRomIsDeletedWithTheFilesItNames() = runBlocking {
        val files = org.robolectric.Robolectric.setupContentProvider(FakeDocuments::class.java, "test.docs")
        val folder = "card:ROMs/psx"
        val tree = DocumentsContract.buildTreeDocumentUri("test.docs", "card:ROMs")
        fun game(name: String, system: String = "psx", path: String = folder) = discovered("rom:$name", name, GameSource.EMULATION).copy(
            launchExtras = mapOf(
                Emulation.EXTRA_SYSTEM to system,
                Emulation.EXTRA_DOCUMENT_ID to "$path/$name",
                Emulation.EXTRA_DOCUMENT_URI to DocumentsContract.buildDocumentUriUsingTree(tree, "$path/$name").toString(),
            ),
        )
        val playlist = game("Crash.m3u")
        val compiled = game("Odyssey.nup", "switch", "card:Peanuts Native/0100000000010000")
        files.texts["$folder/Crash.m3u"] = "#EXTM3U\nCrash (Disc 1).cue\n../snes/Other.sfc\n"
        files.texts["$folder/Crash (Disc 1).cue"] = "FILE \"Crash (Track 1).bin\" BINARY\n  TRACK 01 MODE2/2352\nFILE \"Gone.bin\" BINARY\n"
        listOf("Crash.m3u" to 1L, "Crash (Disc 1).cue" to 2L, "Crash (Track 1).bin" to 100L, "Crash Bash.chd" to 50L).forEach { (name, size) -> files.sizes["$folder/$name"] = size }
        files.sizes["card:ROMs/snes/Other.sfc"] = 7L
        files.sizes["card:Peanuts Native/0100000000010000/Odyssey.nup"] = 9L
        val roms = FakeSource(GameSource.EMULATION)
        roms.games = listOf(playlist, compiled)
        val repo = repository(listOf(roms))
        repo.refresh()

        assertEquals(RomFiles(3, 103L), repo.romFiles(playlist.id))
        files.deletable = false
        assertFalse("no write access", repo.deleteRom(playlist.id))
        assertEquals(6, files.sizes.size)
        files.deletable = true
        assertFalse("Peanuts' own game", repo.deleteRom(compiled.id))
        assertFalse("not a ROM", repo.deleteRom("rom:nothing"))
        assertEquals(6, files.sizes.size)
        assertTrue(repo.deleteRom(playlist.id))
        assertEquals(setOf("$folder/Crash Bash.chd", "card:ROMs/snes/Other.sfc", "card:Peanuts Native/0100000000010000/Odyssey.nup"), files.sizes.keys)
        assertNull("gone already", repo.romFiles(playlist.id))
    }

    @Test
    fun aSheetNamesOnlyFilesBesideIt() {
        assertEquals(listOf("a b.bin", "c.bin"), RomFiles.beside("g.cue", "FILE \"a b.bin\" BINARY\r\nfile c.bin BINARY\nFILE \"../x.bin\" BINARY\nFILE \"/sdcard/y.bin\" BINARY"))
        assertEquals(listOf("track01.bin", "track 02.raw"), RomFiles.beside("disc.gdi", "2\n1 0 4 2352 track01.bin 0\n2 600 0 2352 \"track 02.raw\" 0"))
        assertEquals(listOf("g.img", "g.sub"), RomFiles.beside("g.ccd", ""))
        assertEquals(emptyList<String>(), RomFiles.beside("g.chd", "FILE a"))
    }

    /** What is on the device shows before the server has answered (user, 2026-12-15). */
    @Test
    fun whatIsKnownShowsBeforeTheNetworkAnswers() = runBlocking {
        val server = kotlinx.coroutines.CompletableDeferred<Unit>()
        val here = discovered("rom:here", "Here", GameSource.EMULATION)
        val late = discovered("romm:late", "Late", GameSource.EMULATION)
        val roms = object : LibrarySource {
            override val source = GameSource.EMULATION
            override val providerPackage: String? = null
            override suspend fun discover() = listOf(here, late)
            override suspend fun discover(early: suspend (List<DiscoveredGame>) -> Unit): List<DiscoveredGame> {
                early(listOf(here))
                server.await()
                return discover()
            }
        }
        val repo = repository(listOf(roms))
        val refresh = scope.launch { repo.refresh() }
        assertEquals(listOf("rom:here"), repo.games.awaitSize(1).map { it.id })
        server.complete(Unit)
        refresh.join()
        assertEquals(setOf("rom:here", "romm:late"), repo.games.awaitSize(2).map { it.id }.toSet())
    }

    /** Documents by id with their size, deleted through [android.provider.DocumentsContract]. */
    class FakeDocuments : android.content.ContentProvider() {
        val sizes = mutableMapOf<String, Long>()
        val texts = mutableMapOf<String, String>()
        var deletable = true
        override fun onCreate() = true
        override fun openFile(uri: android.net.Uri, mode: String): android.os.ParcelFileDescriptor {
            val file = java.io.File.createTempFile("sheet", null).apply { writeText(texts.getValue(uri.lastPathSegment!!)) }
            return android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        }
        override fun query(uri: android.net.Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) =
            android.database.MatrixCursor(arrayOf("_size")).also { cursor -> sizes[uri.lastPathSegment]?.let { cursor.addRow(arrayOf(it)) } }
        override fun call(method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle {
            if (!deletable) throw SecurityException("read only")
            @Suppress("DEPRECATION")
            val uri = extras?.getParcelable<android.net.Uri>("uri")
            sizes.remove(uri?.lastPathSegment)
            return android.os.Bundle()
        }
        override fun getType(uri: android.net.Uri): String? = null
        override fun insert(uri: android.net.Uri, values: android.content.ContentValues?): android.net.Uri? = null
        override fun delete(uri: android.net.Uri, selection: String?, args: Array<String>?) = 0
        override fun update(uri: android.net.Uri, values: android.content.ContentValues?, selection: String?, args: Array<String>?) = 0
    }

    private fun repository(sources: List<LibrarySource> = listOf(native, gameNative)) = AndroidLibraryRepository(
        context = RuntimeEnvironment.getApplication(),
        database = db,
        scope = scope,
        sources = sources,
        clock = { 5_000L },
    )

    private suspend fun StateFlow<List<GameEntry>>.awaitSize(size: Int): List<GameEntry> =
        withTimeout(5_000) { first { it.size == size } }

    private fun discovered(id: String, title: String, source: GameSource = GameSource.ANDROID_NATIVE) =
        DiscoveredGame(id = id, title = title, packageName = "pkg.$id", componentClass = null, source = source)

    private class FakeSource(override val source: GameSource) : LibrarySource {
        @Volatile var providerFailure: Exception? = null
        override val providerPackage: String?
            get() {
                providerFailure?.let { throw it }
                return null
            }
        @Volatile var games: List<DiscoveredGame> = emptyList()
        var failure: Exception? = null
        override var folderProblem: String? = null

        override suspend fun discover(): List<DiscoveredGame> {
            failure?.let { throw it }
            return games
        }
    }
}
