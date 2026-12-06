package dev.odinportal.lumen.home.shell

import android.util.Log
import dev.odinportal.lumen.home.screens.PC_OFFLINE
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.odinportal.lumen.core.capability.CapabilityProbe
import dev.odinportal.lumen.core.launch.GameLauncher
import dev.odinportal.lumen.core.launch.LaunchResult
import dev.odinportal.lumen.core.library.GameSource
import dev.odinportal.lumen.core.library.GameEntry
import dev.odinportal.lumen.core.session.EndedSession
import dev.odinportal.lumen.core.library.InstallState
import dev.odinportal.lumen.core.library.Integrations
import dev.odinportal.lumen.core.library.LibraryRepository
import dev.odinportal.lumen.core.metadata.GameMetadata
import dev.odinportal.lumen.core.metadata.IngestState
import dev.odinportal.lumen.core.metadata.MetadataRepository
import dev.odinportal.lumen.core.settings.MediaConsent
import dev.odinportal.lumen.core.settings.MediaDownloads
import dev.odinportal.lumen.core.settings.NotificationSettings
import dev.odinportal.lumen.core.settings.TrailerCacheSize
import dev.odinportal.lumen.core.settings.UiSettings
import dev.odinportal.lumen.core.settings.UiSettingsRepository
import dev.odinportal.lumen.core.steam.SteamAccount
import dev.odinportal.lumen.home.input.InputAction
import dev.odinportal.lumen.home.input.InputSink
import dev.odinportal.lumen.home.media.CaptureLibrary
import dev.odinportal.lumen.home.media.CaptureStore
import dev.odinportal.lumen.home.media.NoCaptures
import dev.odinportal.lumen.home.media.TrailerController
import dev.odinportal.lumen.home.media.TrailerSlot
import dev.odinportal.lumen.home.media.TrailerState
import androidx.compose.runtime.snapshotFlow
import dev.odinportal.lumen.home.media.SongSource
import dev.odinportal.lumen.home.media.SongPlayer
import dev.odinportal.lumen.home.media.NoSongs
import dev.odinportal.lumen.home.media.AmbientInputs
import dev.odinportal.lumen.home.media.AmbientMusic
import dev.odinportal.lumen.home.media.AmbientPlayer
import dev.odinportal.lumen.home.media.GameMusic
import dev.odinportal.lumen.home.media.NoAmbientPlayer
import dev.odinportal.lumen.home.media.TrailerFormat
import dev.odinportal.lumen.home.media.TrailerPlayerFactory
import dev.odinportal.lumen.home.media.TrailerPolicy
import dev.odinportal.lumen.home.sound.SoundPlayer
import dev.odinportal.lumen.home.sound.UiSound
import dev.odinportal.lumen.home.sound.UiSounds
import dev.odinportal.lumen.home.ui.GameView
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.label
import dev.odinportal.lumen.privileged.PackageRunState
import dev.odinportal.lumen.privileged.PrivilegedGateway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import dev.odinportal.lumen.home.theme.SeleneWallpapers
import dev.odinportal.lumen.home.update.UpdateStatus
import dev.odinportal.lumen.core.library.LibraryFolderSetup
import dev.odinportal.lumen.core.library.SafLocation
import androidx.core.net.toUri
import dev.odinportal.lumen.home.screens.treeFolderLabel
import dev.odinportal.lumen.home.update.updateNotice
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.abs

class ShellDependencies(
    val library: LibraryRepository,
    val libraryActions: LibraryActions,
    val metadata: MetadataRepository,
    val artworkKeys: ArtworkKeys,
    /** The optional Steam account; signed out, Lumen works exactly as without it. */
    val steam: SteamAccount,
    val mediaStorage: MediaStorage,
    val folderPicker: FolderPicker,
    val launcher: GameLauncher,
    val uiSettingsRepository: UiSettingsRepository,
    val uiSettings: StateFlow<UiSettings>,
    val capabilityProbe: CapabilityProbe,
    val privileged: PrivilegedGateway,
    val preferences: ShellPreferences,
    val homeAlias: HomeAliasControl,
    val systemActions: SystemActions,
    val sourceApps: SourceApps,
    val sounds: SoundPlayer,
    val trailerPlayers: TrailerPlayerFactory,
    val idle: IdleController,
    /** Main-thread scope that outlives a single screen (notices, settings writes, refreshes). */
    val scope: CoroutineScope,
    val versionName: String,
    /** Monotonic milliseconds, for the move-tick throttle. */
    val clock: () -> Long,
    val trailerPolicy: TrailerPolicy = TrailerPolicy(),
    val launchCover: LaunchCoverPort = NoLaunchCover,
    val processes: GameProcesses = NoGameProcesses,
    /** The play sessions of the games Lumen starts: one per launch, however often the player comes back to Lumen. */
    val sessionTracker: dev.odinportal.lumen.core.session.SessionTracker = NoSessionTracker,
    val closer: GameCloserPort = NoGameCloser,
    val gamePause: GamePausePort = NoGamePause,
    /** What Lumen's accessibility service saw of how the game left the front (a self-exit, or the player leaving). */
    val frontSignals: GameFrontSignals = NoFrontSignals,
    /** Selene's Activity figures from the play sessions, each counted for the game the given function names (none: left out). */
    val activity: suspend (gameIdFor: (String) -> String?) -> dev.odinportal.lumen.core.session.PlayActivity = { dev.odinportal.lumen.core.session.PlayActivity.EMPTY },
    val songs: SongSource = NoSongs,
    val songPlayers: () -> SongPlayer = { error("No song player in this build") },
    /** The background music's player (Selene OST, D-4). */
    val ambientPlayers: () -> AmbientPlayer = { NoAmbientPlayer },
    val captureStore: CaptureStore = NoCaptures,
    /** Every play session, the open ones until the given time (which game a capture shows). */
    val sessions: suspend (Long) -> List<dev.odinportal.lumen.core.session.PlaySession> = { emptyList() },
    /** Selene's Store: free games, sales and new releases from the stores (keyless feeds); null in tests. */
    val store: dev.odinportal.lumen.core.store.StoreCatalog? = null,
    val deviceControls: DeviceControls = NoDeviceControls,
    /** Selene's News: the headlines from the followed feeds; null in tests. */
    val news: dev.odinportal.lumen.core.news.NewsCatalog? = null,
    /** GameNative's compatibility verdicts (its public list), shown with a GameNative game's stats. */
    val gameNativeCompat: dev.odinportal.lumen.core.library.GameNativeCompatibility = dev.odinportal.lumen.core.library.NoGameNativeCompatibility,
    /** When each achievement was first seen unlocked (Steam doesn't say when): the game lists' and the hub's "latest". */
    val achievementsSeen: dev.odinportal.lumen.home.screens.AchievementSeenStore =
        dev.odinportal.lumen.home.screens.AchievementSeenStore(java.io.File(System.getProperty("java.io.tmpdir"), "lumen-achievements-seen-${System.nanoTime()}.json")),
    val backupFiles: BackupFiles = NoBackupFiles,
    val profileStore: ProfileStore = MemoryProfileStore(),
    /** The signed-in player's own collections. */
    val collectionStore: CollectionStore = MemoryCollectionStore(),
    /** Selene's update check against the public repository's releases; null in tests. */
    val updates: dev.odinportal.lumen.home.update.UpdateCheck? = null,
    val updateInstaller: dev.odinportal.lumen.home.update.UpdateInstaller? = null,
    val ownWallpapers: OwnWallpapers = NoOwnWallpapers,
    val avatars: AvatarPictures = NoAvatarPictures,
    val gameDownloads: GameDownloads = NoGameDownloads,
    /** The parent's PIN for kids' profiles, as its salted hash. */
    val parentalPin: PinStore = MemoryPinStore(),
    /** The optional RetroAchievements account: ROMs' achievements. */
    val retro: dev.odinportal.lumen.core.retro.RetroAchievements = dev.odinportal.lumen.core.retro.NoRetroAchievements,
    /** Settings > Report a problem's build, device and log details. */
    val problemReport: dev.odinportal.lumen.home.report.ProblemReportSource = dev.odinportal.lumen.home.report.NoProblemReportSource,
    /** PC streaming (Sunshine, Apollo): the host's games imported and launched through Moonlight. */
    val pcHosts: dev.odinportal.lumen.core.pchost.PcHosts = dev.odinportal.lumen.core.pchost.NoPcHosts,
)

/** A hint shown in the hint bar: a glyph for [action] and its label. */
/** [hold]: what holding the button does, small under the label (Selene's "Hold: Search"). */
data class Hint(val action: InputAction, val label: String, val hold: String? = null)

data class HintSet(val left: List<Hint>, val right: List<Hint>)

/** What a notice says by its mark: a problem (!), something done (a tick) or news (i). */
enum class NoticeKind { ALERT, DONE, INFO }

data class Notice(val id: Long, val title: String, val body: String, val kind: NoticeKind = NoticeKind.ALERT)

/** Selene's progress card (ProgressToast) for the media download: what is being fetched, how far, then "Downloaded". */
data class DownloadCard(val title: String, val line: String, val count: String, val done: Int, val total: Int, val finished: Boolean) {
    val fraction: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
}

fun interface ScreenInputHandler {
    /** Returns true when the action was handled by the screen. */
    fun handle(action: InputAction, isRepeat: Boolean): Boolean
}

@Stable
class ShellController(val deps: ShellDependencies, startWithOnboarding: Boolean) : InputSink {
    val navigator = ShellNavigator(Destination.Home)

    private val handlers = HashMap<Long, ScreenInputHandler>()
    val hints = mutableStateMapOf<Long, HintSet>()

    /** The Settings row last focused; Settings opens on it again (Selene's `lastKey`), for as long as Lumen runs. */
    var lastSettingsKey: String? = null

    var notice by mutableStateOf<Notice?>(null)
        private set
    private var noticeJob: Job? = null
    private var nextNoticeId = 0L

    private var refreshJob: Job? = null

    /** The open Selene dialog; while one is open it takes every input. */
    var dialog by mutableStateOf<ShellDialog?>(null)
        private set

    var downloadCard by mutableStateOf<DownloadCard?>(null)
        private set

    /** A game GameNative is downloading (its notification's progress), and its finishing line for a moment after. */
    var providerDownloadCard by mutableStateOf<DownloadCard?>(null)
        private set
    private var providerCardHide: Job? = null

    /** Selene's session card after a game: up for [SESSION_CARD_MILLIS], the download card steps aside meanwhile. */
    var sessionCard by mutableStateOf<SessionCard?>(null)
        private set
    private var sessionCardJob: Job? = null
    private var nextSessionCardId = 0L
    private var downloadCardShownAt = 0L
    private var downloadCardHide: Job? = null

    /** Bytes the downloaded media uses on disk; null until measured. */
    var mediaBytes by mutableStateOf<Long?>(null)
        private set

    val sounds = UiSounds(
        player = deps.sounds,
        enabled = { deps.preferences.interfaceSounds.value },
        volumePercent = { deps.preferences.soundVolume.value },
        clock = deps.clock,
    )

    /** The selected game's song (Selene's UniPlaySong behaviour). */
    val music = GameMusic(deps.scope, deps.songs, deps.songPlayers)

    /** Selene's background music (UniPlaySong's default track) whenever no game song or trailer sound plays (D-4). */
    val ambient = AmbientMusic(deps.scope, deps.ambientPlayers)

    /** From Play until Lumen leaves the front: the background music fades out under the loading screen. */
    private var holdMusicForLaunch by mutableStateOf(false)
    /** Every Steam game's achievements together (Selene's Achievements card and hub). */
    val achievementsHub = dev.odinportal.lumen.home.screens.AchievementsHubData(deps.scope, deps.steam, deps.achievementsSeen, games = {
        deps.library.games.value
            .mapNotNull { game -> dev.odinportal.lumen.home.screens.steamAppIdOf(game.id)?.let { Triple(game.id, it, game.title) to (game.lastPlayedAtMillis ?: 0L) } }
            .sortedByDescending { it.second }
            .map { it.first }
            .distinctBy { it.second }
    })

    /** The player's own collections (the home's filters after the built-in ones). */
    val collections = GameCollections(deps.collectionStore)

    /** Selene's profiles: who's playing on this Odin. */
    val profiles = ProfileManager(deps, collections = { collections.all.value }) { profile ->
        val wallpaper = shuffledWallpaper(profile.id, profile.wallpaper) ?: profile.wallpaper
        deps.uiSettingsRepository.update { it.copy(themeId = profile.themeId, wallpaper = wallpaper, homeBackground = profile.homeBackground) }
        deps.preferences.setHomeMode(profile.homeMode)
        deps.library.games.value.forEach { game ->
            val wanted = game.id in profile.favourites
            if (game.isFavourite != wanted) deps.libraryActions.setFavourite(game.id, wanted)
        }
        collections.replaceAll(profile.collections)
    }
    val captures = CaptureLibrary(deps.scope, deps.captureStore, deps.sessions, titles = { deps.library.games.value.associate { it.id to it.title } })

    val trailers = TrailerController(deps.scope, deps.trailerPlayers, deps.trailerPolicy) { request ->
        if (request.source.format == TrailerFormat.YOUTUBE) deps.metadata.markTrailerUnplayable(request.gameId, request.source.uri)
    }

    /** A move action is being handled: the focus change it causes plays the move tick. */
    private var moveInFlight = false
    private var launchedSinceResume = false

    /** Called when input only woke the screen from dim or the idle screen; the input is swallowed. */
    var onWake: () -> Unit = {}

    /** The system keyboard came up or went away; it may have taken a held key's release, so held directions are dropped. */
    var onKeyboardToggled: () -> Unit = {}

    /** Called when a game launch started, before Lumen leaves the foreground. */
    var onGameStarted: () -> Unit = {}

    /** Lumen is resumed (its songs may play); false while a game or another app is in front. */
    private var lumenInFront by mutableStateOf(true)

    /** Battery saver on now: trailers, songs and ambient motion rest, 60 Hz, downloads wait for the charger. */
    var batterySaving by mutableStateOf(false)
        private set

    /** The background the look picker is trying out (Selene's live background preview), or null. */
    var backdropPreview by mutableStateOf<dev.odinportal.lumen.home.screens.ShellBackdropPreview?>(null)

    /** Whether Home has a game's art up (Selene's backdrop shows behind everything else, and its video rests meanwhile). */
    var homeArtShown by mutableStateOf(false)
    private var batteryPercent: Int? = null
    private var batteryCharging = false

    init {
        if (startWithOnboarding) navigator.navigate(Destination.Onboarding)
        deps.gamePause.onResumeRequested = ::resumeRunningGame
        // the in-game quick panel's Close game: the same Close game, once a restored session is known
        deps.gamePause.onCloseRequested = { deps.scope.launch { restore.join(); closeRunningGame() } }
        deps.frontSignals.onGameWindowChanged = ::onGameWindowChanged
        // back in the game some other way than Lumen (recents, a notification): Lumen's next return may be its quitting
        deps.frontSignals.onGameShown = { if (!lumenInFront && runningGameId != null) awayInGame = true }
        // the Steam sign-in runs out in two weeks: said once, gently; the account row keeps saying it
        deps.scope.launch {
            kotlinx.coroutines.yield()
            val soon = deps.steam.state.first { (it as? dev.odinportal.lumen.core.steam.SteamAccountState.SignedIn)?.signInByMillis != null }
            val at = (soon as dev.odinportal.lumen.core.steam.SteamAccountState.SignedIn).signInByMillis ?: return@launch
            showNotice("Steam sign-in", dev.odinportal.lumen.core.steam.SteamPlayerErrors.signInBy(at), NoticeKind.INFO)
        }
        deps.scope.launch {
            val current = deps.uiSettingsRepository.settings.first().wallpaper
            shuffledWallpaper(profiles.active?.id, current)?.let { next ->
                deps.uiSettingsRepository.update { if (it.wallpaper == current) it.copy(wallpaper = next) else it }
            }
        }
        // one of the user's own wallpapers that can't be read any more (another folder picked, the file gone, a backup
        // from another install): back to the theme's own, as Selene does for a missing file
        deps.scope.launch {
            combine(deps.uiSettingsRepository.settings.map { it.wallpaper }.distinctUntilChanged(), deps.ownWallpapers.folder) { wallpaper, _ -> wallpaper }
                .collect { wallpaper ->
                    if (wallpaper != null && SeleneWallpapers.isOwn(wallpaper) && !deps.ownWallpapers.readable(wallpaper)) {
                        deps.uiSettingsRepository.update { if (it.wallpaper == wallpaper) it.copy(wallpaper = null) else it }
                    }
                }
        }
        trailers.setPreviewSound(deps.preferences.trailerSound.value)
        deps.scope.launch { deps.preferences.trailerSound.collect { trailers.setPreviewSound(it) } }
        // Settings > Spotlight's Trailer delay and Idle screen
        deps.scope.launch { deps.uiSettings.map { it.spotlight.trailerDelay }.distinctUntilChanged().collect(trailers::setAutoplayDelay) }
        deps.scope.launch { deps.uiSettings.map { it.spotlight.idleScreen }.distinctUntilChanged().collect(deps.idle::setIdleScreenAfter) }
        deps.scope.launch {
            val ids = deps.library.games.map { games -> games.map { it.id } }.distinctUntilChanged()
            val allowed = deps.mediaStorage.downloads.map { it?.allowed == true }.distinctUntilChanged()
            combine(ids, allowed) { gameIds, downloadsAllowed -> if (downloadsAllowed) gameIds else emptyList() }
                .collect { gameIds -> if (gameIds.isNotEmpty()) deps.metadata.requestIngest(gameIds) }
        }
        deps.scope.launch { deps.metadata.ingestState.collect(::showDownloadProgress) }
        deps.scope.launch {
            var previous = emptyList<ProviderDownload>()
            deps.gameDownloads.active.collect { now ->
                showProviderDownloads(previous, now)
                previous = now
            }
        }
        deps.scope.launch { deps.preferences.batterySaver.collect { onBattery(batteryPercent, batteryCharging) } }
        deps.scope.launch {
            combine(deps.preferences.gameSongs, deps.preferences.songsWithoutTrailers, deps.preferences.musicVolume) { songs, alone, volume ->
                Triple(songs, alone, volume)
            }.collect { (songs, alone, volume) -> music.setPreferences(songs, alone, volume) }
        }
        deps.scope.launch {
            snapshotFlow {
                val playing = trailers.state as? TrailerState.Playing
                val card = playing != null && playing.showingFrames && playing.request.slot != TrailerSlot.VIEWER
                card to (card && trailers.soundOn)
            }.collect { (card, sound) -> music.setTrailer(card, sound) }
        }
        deps.scope.launch {
            combine(deps.preferences.backgroundMusic, deps.preferences.musicVolume) { on, volume -> on to volume }
                .collect { (on, volume) -> ambient.update { it.copy(enabled = on, volume = volume) } }
        }
        deps.scope.launch { deps.gamePause.paused.collect { paused -> ambient.update { it.copy(gamePaused = paused) } } }
        deps.scope.launch { deps.idle.state.collect { idle -> ambient.update { it.copy(idle = idle.screenDimmed || idle.idleScreen) } } }
        deps.scope.launch {
            snapshotFlow {
                // any trailer heard (a card, the viewer, a Store page): Selene's music pauses under a trailer's sound
                val heard = (trailers.state as? TrailerState.Playing)?.showingFrames == true && trailers.soundOn
                AmbientInputs(
                    inFront = lumenInFront, launching = holdMusicForLaunch, gameSong = music.songPlaying, trailerSound = heard,
                    batterySaving = batterySaving,
                )
            }.collect { now ->
                ambient.update {
                    it.copy(
                        inFront = now.inFront, launching = now.launching, gameSong = now.gameSong, trailerSound = now.trailerSound,
                        batterySaving = now.batterySaving,
                    )
                }
            }
        }
        deps.scope.launch {
            combine(
                snapshotFlow { !batterySaving && lumenInFront && navigator.current.destination.let { it == Destination.Home || it is Destination.Details } },
                deps.idle.state,
            ) { browsing, idle ->
                browsing && !idle.screenDimmed && !idle.idleScreen
            }.collect(music::setActive)
        }
    }


    private fun showDownloadProgress(state: IngestState) {
        when (state) {
            is IngestState.Running -> {
                downloadCardHide?.cancel()
                val shown = downloadCard
                if (shown == null || shown.finished) downloadCardShownAt = deps.clock()
                if (shown == null) playCardSound(UiSound.OPEN_PANEL)
                val count = "${(state.done + 1).coerceAtMost(state.total)} of ${state.total}"
                downloadCard = DownloadCard(
                    title = DOWNLOAD_CARD_TITLE,
                    line = listOfNotNull(state.currentTitle, count).joinToString(" · "),
                    count = count,
                    done = state.done,
                    total = state.total,
                    finished = false,
                )
            }
            IngestState.Idle -> {
                val shown = downloadCard ?: return
                if (shown.finished) return
                downloadCard = shown.copy(line = "Downloaded", done = shown.total, finished = true)
                val wait = maxOf(DOWNLOAD_CARD_AFTER_DONE_MILLIS, DOWNLOAD_CARD_MIN_SHOWN_MILLIS - (deps.clock() - downloadCardShownAt))
                downloadCardHide = deps.scope.launch {
                    delay(wait)
                    downloadCard = null
                }
            }
            is IngestState.Paused -> {
                downloadCardHide?.cancel()
                downloadCard = null
            }
        }
    }

    /** GameNative's download progress as a card like Game media's; a finished one says it's ready and the library rescans. */
    private fun showProviderDownloads(previous: List<ProviderDownload>, now: List<ProviderDownload>) {
        val current = now.firstOrNull()
        if (current != null) {
            providerCardHide?.cancel()
            if (providerDownloadCard == null) playCardSound(UiSound.OPEN_PANEL)
            providerDownloadCard = DownloadCard(
                title = "GameNative",
                line = "Downloading ${current.title} · ${current.percent}%",
                count = "${current.percent}%",
                done = current.percent,
                total = 100,
                finished = false,
            )
            return
        }
        val last = previous.firstOrNull() ?: return
        // gone before the end (cancelled, failed, paused, or notification access went away): no "ready" for it
        if (last.percent < DOWNLOAD_DONE_PERCENT) {
            providerDownloadCard = null
            return
        }
        val finished = last
        playCardSound(UiSound.SUCCESS)
        providerDownloadCard = DownloadCard("GameNative", "${finished.title} is ready to play", "100%", 100, 100, finished = true)
        refreshLibrary()
        providerCardHide = deps.scope.launch {
            delay(notifications.time.of(PROVIDER_CARD_AFTER_DONE_MILLIS))
            providerDownloadCard = null
        }
    }

    fun openDialog(dialog: ShellDialog) {
        if (this.dialog != null) return
        dialog.opened(deps.clock())
        this.dialog = dialog
        sounds.play(UiSound.ALERT)
    }

    private fun handleDialog(open: ShellDialog, action: InputAction) {
        when (open.handle(action, deps.clock())) {
            DialogOutcome.NONE -> Unit
            DialogOutcome.MOVED -> sounds.play(UiSound.MOVE)
            DialogOutcome.TOGGLED -> sounds.play(UiSound.KEY)
            DialogOutcome.YES, DialogOutcome.NO -> closeDialog(open)
        }
    }

    /** Taps on the dialog (touch): the same outcomes as the buttons. */
    fun tapDialogSwitch(index: Int) {
        val open = dialog ?: return
        if (open.tapSwitch(index) == DialogOutcome.TOGGLED) sounds.play(UiSound.KEY)
    }

    fun tapDialogAnswer(yes: Boolean) {
        val open = dialog ?: return
        if (open.answer(yes) != DialogOutcome.NONE) closeDialog(open)
    }

    private fun closeDialog(open: ShellDialog) {
        if (dialog === open) dialog = null
    }

    /**
     * Selene's "Download game media?" (GamesSetup.Question): what is downloaded with rough sizes, a switch for art and
     * one for trailers, Download or Not now. [unasked] when it comes up on its own on the first home with games.
     */
    fun askMediaDownloads(unasked: Boolean) {
        val current = deps.mediaStorage.downloads.value ?: return
        if (current.allowed) return
        openDialog(
            ShellDialog(
                icon = LumenIcon.INSTALL,
                title = "Download game media?",
                body = "Art, details and trailers from Steam, IGDB, RAWG and SteamGridDB.",
                yesLabel = "Download",
                noLabel = "Not now",
                warning = false,
                widthSu = ShellDialog.WIDE_WIDTH,
                scrimAlpha = if (unasked) ShellDialog.DEEP_SCRIM else ShellDialog.SCRIM,
                switches = listOf(
                    DialogSwitch("Game art", GAME_ART_ABOUT, current.gameArt),
                    DialogSwitch("Trailers", trailersAbout(current.trailerCache), current.trailers),
                ),
                startOnYes = true,
                unasked = unasked,
                onYes = { choices ->
                    sounds.play(UiSound.SUCCESS)
                    updateDownloads { it.copy(consent = MediaConsent.ALLOWED, gameArt = choices[0], trailers = choices[1]) }
                },
                onNo = {
                    sounds.play(UiSound.BACK)
                    if (current.consent == MediaConsent.UNASKED) updateDownloads { it.copy(consent = MediaConsent.NOT_NOW) }
                },
            ),
        )
    }

    /** Selene's "Stop downloads?" (SettingsScreen.ConfirmStopDownloads). */
    fun askStopMediaDownloads() {
        openDialog(
            ShellDialog(
                icon = LumenIcon.DOWNLOADING,
                title = "Stop downloads?",
                body = "Downloaded files stay.",
                yesLabel = "Stop",
                noLabel = "Keep running",
                warning = false,
                widthSu = ShellDialog.WIDTH,
                onYes = {
                    sounds.play(UiSound.CONFIRM)
                    updateDownloads { it.copy(consent = MediaConsent.NOT_NOW) }
                },
                onNo = { sounds.play(UiSound.BACK) },
            ),
        )
    }

    /** "Clear downloaded media?" in Selene's warning look; [bytes] is the size shown in Settings. */
    fun askClearMedia(bytes: Long?) {
        val amount = bytes?.let { "${formatBytes(it)} of " }.orEmpty()
        openDialog(
            ShellDialog(
                icon = LumenIcon.DELETE,
                title = "Clear downloaded media?",
                body = "Removes ${amount}art and cached trailers.",
                yesLabel = "Clear",
                noLabel = "Keep",
                warning = true,
                widthSu = ShellDialog.WIDTH,
                onYes = { clearMedia() },
                onNo = { sounds.play(UiSound.BACK) },
            ),
        )
    }

    private fun clearMedia() {
        deps.scope.launch {
            try {
                deps.mediaStorage.clear()
                sounds.play(UiSound.SUCCESS)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice("Couldn't clear downloaded media", error.message ?: error::class.java.simpleName)
            }
            refreshMediaBytes()
        }
    }

    fun refreshMediaBytes() {
        deps.scope.launch {
            mediaBytes = try {
                deps.mediaStorage.usedBytes()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice("Couldn't measure downloaded media", error.message ?: error::class.java.simpleName)
                null
            }
        }
    }

    fun updateDownloads(transform: (MediaDownloads) -> MediaDownloads) {
        deps.scope.launch {
            try {
                deps.mediaStorage.update(transform)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice("Couldn't save the download settings", error.message ?: error::class.java.simpleName)
            }
        }
    }

    fun registerHandler(entry: BackStackEntry, handler: ScreenInputHandler) {
        handlers[entry.id] = handler
    }

    fun unregisterHandler(entry: BackStackEntry, handler: ScreenInputHandler) {
        if (handlers[entry.id] === handler) handlers.remove(entry.id)
    }

    fun setHints(entry: BackStackEntry, hintSet: HintSet) {
        if (hints[entry.id] != hintSet) hints[entry.id] = hintSet
    }

    fun clearHints(entry: BackStackEntry) {
        hints.remove(entry.id)
    }

    override fun onAction(action: InputAction, isRepeat: Boolean) {
        val wasAsleep = deps.idle.onInput()
        if (wasAsleep) {
            onWake()
            return
        }
        dialog?.let { open ->
            handleDialog(open, action)
            return
        }
        pinPad?.let { pad ->
            handlePin(pad, pad.handle(action, deps.processes.now()))
            return
        }
        val entry = navigator.current
        moveInFlight = action.isMove
        val handled = try {
            handlers[entry.id]?.handle(action, isRepeat) ?: false
        } finally {
            moveInFlight = false
        }
        if (handled) return
        when (action) {
            InputAction.BACK -> if (!isRepeat) back()
            InputAction.STICK_PRESS -> if (!isRepeat && trailers.toggleSound()) sounds.play(UiSound.MOVE)
            else -> Unit
        }
    }

    /** The right stick's vertical push past its dead zone (-1 up to 1 down), 0 at rest. Screens scroll with it. */
    var rightStickY by mutableFloatStateOf(0f)
        private set

    fun onRightStick(x: Float, y: Float) {
        val push = if (abs(y) < RIGHT_STICK_DEAD_ZONE || abs(y) < abs(x)) 0f else y
        if (push != 0f && deps.idle.onInput()) {
            onWake()
            rightStickY = 0f
            return
        }
        rightStickY = push
    }

    /** Focus moved to another element of the current screen. Ticks only when a move press caused it. */
    fun onFocusMoved() {
        if (moveInFlight) sounds.play(UiSound.MOVE)
    }

    fun back(): Boolean {
        val moved = navigator.back()
        if (moved) sounds.play(UiSound.BACK)
        return moved
    }

    fun navigate(destination: Destination) {
        if (navigator.current.destination == destination) return
        // a kids' profile doesn't reach the Store, News, setup screens or games it isn't allowed
        if (!KidsRules.allows(destination, profiles.activeKids)) return
        sounds.play(
            when (destination) {
                Destination.Settings, is Destination.Details, is Destination.GameOptions, is Destination.Achievements, Destination.Search, Destination.Activity, Destination.Surprise, Destination.Captures, is Destination.CaptureView, Destination.AchievementsHub, Destination.News, Destination.NewsFeeds, Destination.Store, is Destination.StoreGame, Destination.StoreApps, Destination.StoreCurrency, Destination.Update, is Destination.Who, is Destination.ProfileEdit, Destination.SetupCheck, Destination.GameSources, Destination.Capabilities, Destination.Collections, is Destination.CollectionName, is Destination.GameName -> UiSound.OPEN_PANEL
                else -> UiSound.CONFIRM
            },
        )
        navigator.navigate(destination)
    }

    /** The game whose loading screen Lumen shows in its own window (when the loading-screen service is off). */
    /**
     * The game Lumen started that is still open in the background (Selene's Now playing): A resumes it, X closes it.
     * Known only with usage access; without it Lumen doesn't claim a game is still running.
     */
    var runningGameId by mutableStateOf<String?>(null)
        private set
    private var runningPackage: String? = null
    private var runningSince = 0L

    /** The running game plays inside its runner's app (GameNative): see [GameExit.privileged]. */
    private var runningHosted = false

    /** A privileged look saw the running game's own processes (for a hosted game: it got past its runner's library). */
    private var seenPlaying = false

    /** What the last privileged look saw of the running game (null: none could look). */
    private var lastRunState: PackageRunState? = null

    /** Since when privileged looks have seen the hosted game's runner open with none of the game's processes. */
    private var hostedIdleSince: Long? = null

    /** Lumen left the front for the running game (a launch or Resume) and hasn't been back since. */
    private var awayInGame = false

    /**
     * When Lumen last came back by itself while the loading screen still hid the running game's launch: an end confirmed
     * soon after ([BEFORE_SHOWN_CONFIRM_MILLIS]) is a launch that closed before the game started, however long it took.
     */
    private var backBeforeShownAt: Long? = null

    /** An intent brought Lumen forward while it was away (Home with Lumen as the home app, its icon, the Guide fade). */
    private var broughtBack = false

    /**
     * The game Lumen last took for ended only because Lumen came to the front by itself (no privileged look could
     * confirm it): A starts it with the resume intent, which brings its task back as it was if it was still open.
     */
    private var inferredEnd: String? = null

    /** The looks at the running game while Lumen is in front (privileged; every few seconds). */
    private var runningWatch: Job? = null

    /** A look after a window change of a hosted game is waiting. */
    private var windowLook: Job? = null

    /** Sessions that ended while Lumen was away: their card shows once Lumen is in front. */
    private var endedWhileAway: List<EndedSession> = emptyList()

    /**
     * Lumen was killed (or its screen rebuilt) while a game it started ran: the game's session is still open, and if
     * Android says the game is still open it is Now playing again. Lumen's first resume waits for this.
     */
    private val restore: Job = deps.scope.launch { restoreRunningGame() }


    /** [percent] and [charging] from the battery; the saver setting decides whether Lumen saves now. */
    fun onBattery(percent: Int?, charging: Boolean) {
        batteryPercent = percent
        batteryCharging = charging
        batterySaving = deps.preferences.batterySaver.value.active(percent, charging)
        applyMetadataPause()
    }


    /** Downloads wait while a game runs, and on battery saver away from the charger. */
    private fun applyMetadataPause() {
        when {
            !lumenInFront -> deps.metadata.setPaused(true, "A game is running")
            batterySaving && !batteryCharging -> deps.metadata.setPaused(true, "Battery saver")
            else -> deps.metadata.setPaused(false)
        }
    }

    /** Selene's closing screen while Close game ends the game. */
    var closingGame by mutableStateOf<GameView?>(null)
        private set

    var launchingGame by mutableStateOf<GameView?>(null)
        private set

    /** False while the loading screen covers a launch: it plays the GameReady chime when the game shows. */
    private var chimeWhenStopped = true

    /**
     * Selene's Play: the loading screen fades in, the game starts behind it, and it stays over the game until the game
     * is there ([LaunchCoverPort]). An owned Steam game GameNative hasn't installed opens the install prompt instead.
     */
    fun launch(game: GameEntry) {
        if (game.id == runningGameId) {
            // back to a game already running: a limit only stops new launches
            resume(game)
            return
        }
        val kids = profiles.activeKids
        if (kids != null) {
            if (!kids.allows(game.id)) return
            if (kids.limit != PlayLimit.OFF) {
                deps.scope.launch {
                    if (PlayTime.reached(kids.limit, kidsPlayedToday())) {
                        showNotice("Play time's up for today", "The daily limit is ${kids.limit.label}.", NoticeKind.INFO)
                    } else {
                        startLaunch(game)
                    }
                }
                return
            }
        }
        startLaunch(game)
    }

    /** The signed-in kids' profile's play time today (0 for anyone else). */
    suspend fun kidsPlayedToday(): Long {
        val kids = profiles.activeKids ?: return 0L
        val now = deps.processes.now()
        return PlayTime.playedToday(deps.sessions(now), kids.signedIn, now, java.time.ZoneId.systemDefault())
    }

    /** The parent's PIN pad on screen; while it is up it takes every input. */
    var pinPad by mutableStateOf<PinPad?>(null)
        private set
    private val pinTries = PinTries()

    /** Bumped when the PIN is set or removed, so screens reading [hasParentalPin] see it at once. */
    private var pinChanges by mutableIntStateOf(0)

    val hasParentalPin: Boolean get() = pinChanges.let { deps.parentalPin.read() != null }

    /** [then] once the parent's PIN is entered ([title] says what for); at once while no PIN is set. */
    fun withParentalPin(title: String, then: () -> Unit) {
        if (deps.parentalPin.read() == null) {
            then()
            return
        }
        openPinPad(PinPad(title, PinPad.Mode.VERIFY, pinTries, check = { ParentalPin.verify(it, deps.parentalPin.read()) }, onVerified = then))
    }

    /** A new parent's PIN, entered twice; kept hashed. [then] runs once it is set. */
    fun chooseParentalPin(then: () -> Unit = {}) {
        openPinPad(
            PinPad("Parental PIN", PinPad.Mode.CREATE, pinTries, onCreated = { pin ->
                deps.parentalPin.write(ParentalPin.hash(pin))
                pinChanges++
                showNotice("PIN set", "", NoticeKind.DONE)
                then()
            }),
        )
    }

    /**
     * Removes the parent's PIN once it is entered again. Only offered while no profile is a kids' profile: a kids'
     * profile is never left without the PIN that keeps it.
     */
    fun removeParentalPin() {
        if (deps.parentalPin.read() == null || profiles.book.profiles.any { it.kids != null }) return
        withParentalPin("Remove PIN") {
            if (profiles.book.profiles.any { it.kids != null }) return@withParentalPin
            deps.parentalPin.write(null)
            pinChanges++
            showNotice("PIN removed", "", NoticeKind.DONE)
        }
    }

    private fun openPinPad(pad: PinPad) {
        if (pinPad != null || dialog != null) return
        pinPad = pad
        sounds.play(UiSound.OPEN_PANEL)
    }

    private fun handlePin(pad: PinPad, outcome: PinOutcome) {
        when (outcome) {
            PinOutcome.NONE -> Unit
            PinOutcome.MOVED -> sounds.play(UiSound.MOVE)
            PinOutcome.TYPED -> sounds.play(UiSound.KEY)
            PinOutcome.WRONG -> sounds.play(UiSound.ALERT)
            PinOutcome.DONE, PinOutcome.CANCELLED -> {
                sounds.play(if (outcome == PinOutcome.DONE) UiSound.SUCCESS else UiSound.BACK)
                if (pinPad === pad) pinPad = null
                pad.finish()
            }
        }
    }

    /** A tap on the PIN pad's key [index] (touch). */
    fun tapPinKey(index: Int) {
        val pad = pinPad ?: return
        handlePin(pad, pad.tap(index, deps.processes.now()))
    }

    private fun startLaunch(game: GameEntry) {
        if (game.hostOffline) {
            // Moonlight would only show a connection error: the player hears it from Lumen instead
            val host = game.launchExtras[dev.odinportal.lumen.core.library.Integrations.MOONLIGHT_EXTRA_NAME]?.takeIf { it.isNotBlank() } ?: "the PC"
            showNotice(PC_OFFLINE, "Turn on $host, then try again.")
            return
        }
        if (game.installState == InstallState.NOT_INSTALLED) {
            // straight to the app that installs it, the title copied for its search (user, 2026-12-05: no prompt first)
            openProviderToInstall(game)
            return
        }
        if (serviceRestore?.isActive == true) return
        if (turnServiceBackOn(thenLaunch = { launch(game) })) return
        // taken for ended only on Lumen's return: if it was still open, its task comes back as it was (no reload)
        val resumeIntent = game.id == inferredEnd
        inferredEnd = null
        val pausedPackage = runningPackage?.takeIf { deps.gamePause.paused.value }
        if (pausedPackage == null) {
            play(game, resume = resumeIntent)
            return
        }
        // another game is paused behind Lumen: it is unfrozen first, as a frozen app can't take a launch
        deps.scope.launch {
            if (!deps.gamePause.end() && pausedPackage == game.packageName) {
                showNotice("Couldn't start ${game.title}", "The game paused in the same app couldn't be resumed.")
                return@launch
            }
            play(game, resume = false)
        }
    }

    /** A lost loading-screen service being turned back on (D-4); a launch waits for it. */
    private var serviceRestore: Job? = null

    /**
     * D-4: Android turned Lumen's accessibility service off (it does when Lumen is force-stopped), so double-Home, the
     * Guide button and the loading screen are gone. Lumen turns it back on through Shizuku with no question; only when it
     * can't is the player asked (D-3's question). Once per start of Lumen. True while it is handled: [thenLaunch] (a
     * launch waiting on it) runs once the service is back, or when the player answers Not now.
     */
    private fun turnServiceBackOn(thenLaunch: (() -> Unit)? = null): Boolean {
        if (dialog != null || !deps.launchCover.serviceLost()) return false
        deps.launchCover.serviceLostAsked()
        serviceRestore = deps.scope.launch {
            val backOn = deps.launchCover.turnBackOn()
            serviceRestore = null
            when {
                backOn -> thenLaunch?.invoke()
                // something else asked meanwhile: the launch isn't held up by a second question
                dialog != null -> thenLaunch?.invoke()
                else -> askToTurnServiceBackOn(onNotNow = thenLaunch ?: {})
            }
        }
        return true
    }

    /** D-3's question, when Lumen couldn't turn the service back on itself. */
    private fun askToTurnServiceBackOn(onNotNow: () -> Unit) {
        openDialog(
            ShellDialog(
                icon = LumenIcon.ACCESSIBILITY,
                title = "Lumen loading screen is off",
                body = "Double Home needs it too.",
                yesLabel = "Turn on",
                noLabel = "Not now",
                warning = false,
                widthSu = ShellDialog.WIDTH,
                scrimAlpha = ShellDialog.DEEP_SCRIM,
                startOnYes = true,
                unasked = true,
                onYes = { openSystemScreen(deps.launchCover::openWatchSettings) },
                onNo = {
                    sounds.play(UiSound.BACK)
                    onNotNow()
                },
            ),
        )
    }

    /** Starts [game] behind the loading screen; [resume] uses the intent that brings back the game's task if it has one. */
    private fun play(game: GameEntry, resume: Boolean) {
        sounds.play(UiSound.GAME_STARTING)
        holdMusicForLaunch = true
        trailers.setResumed(false)
        val view = GameView(game, deps.metadata.all.value[game.id])
        if (deps.launchCover.canCoverGames()) {
            deps.launchCover.show(view, launch = { startGame(game, resume).also { started -> chimeWhenStopped = !started } }) {
                sounds.play(UiSound.GAME_READY)
                // the game is on screen: a look now tells a hosted game's processes from its runner's library later
                deps.scope.launch { if (runningGameId == game.id) privilegedLook(game.packageName) }
            }
            return
        }
        chimeWhenStopped = true
        launchingGame = view
        if (!startGame(game, resume)) launchingGame = null
    }

    /**
     * Selene's ReturnToGame: the running game comes back to the front, no loading screen. A game paused by double-Home is
     * unfrozen first; one that stays frozen isn't brought back (it couldn't draw or take input). A game found gone since
     * Lumen last looked is played again instead.
     */
    private fun resume(game: GameEntry) {
        val pkg = runningPackage ?: game.packageName
        deps.scope.launch {
            val seen = privilegedLook(pkg)
            if (runningGameId != game.id) return@launch
            if (seen == false || (seen == null && deps.processes.isRunning(pkg, runningSince) == false)) {
                playAgain(game)
                return@launch
            }
            bringBack(game)
        }
    }

    private fun bringBack(game: GameEntry) {
        sounds.play(UiSound.CONFIRM)
        trailers.setResumed(false)
        chimeWhenStopped = false
        val hosted = GameExit.isHosted(game.source, runningPackage ?: game.packageName)
        if (!deps.gamePause.paused.value && !hosted) {
            if (!startGame(game, resume = true)) endRunningGame()
            return
        }
        deps.scope.launch {
            if (deps.gamePause.paused.value) {
                when (deps.gamePause.resume()) {
                    PauseResume.STILL_FROZEN -> {
                        trailers.setResumed(lumenInFront)
                        showNotice("Couldn't resume", game.title)
                        return@launch
                    }
                    PauseResume.GONE -> {
                        playAgain(game)
                        return@launch
                    }
                    PauseResume.RESUMED -> Unit
                }
            }
            if (runningGameId != game.id) return@launch
            // GameNative restarts its launch ("Launching game...") on a new LAUNCH_GAME intent: its task is moved instead
            val taskId = if (hosted) withTimeoutOrNull(PRIVILEGED_LOOK_MILLIS) { deps.processes.taskId(runningPackage ?: game.packageName) } else null
            if (runningGameId == game.id && !startGame(game, resume = true, taskId = taskId)) endRunningGame()
        }
    }

    /**
     * Resume found the game gone (crashed, force-stopped, killed while paused): its session ends and it starts again behind
     * the loading screen. The resume intent is used, so a wrong guess only brings the game's task back, never reloads it.
     */
    private fun playAgain(game: GameEntry) {
        val id = runningGameId
        runningGameId = null
        runningPackage = null
        deps.scope.launch {
            deps.gamePause.end()
            // ended before the launch opens the next session
            if (id != null) deps.sessionTracker.onGameEnded(id, deps.processes.now())
            play(game, resume = true)
        }
    }

    /** Home (or Guide) again while the game is paused behind Lumen: Selene's next press goes back to the game. */
    private fun resumeRunningGame() {
        val game = runningGameId?.let { deps.library.game(it) }
        if (game != null) resume(game) else deps.scope.launch { deps.gamePause.resume() }
    }

    /** Selene's Close game: the closing screen over the home while the game's process is ended. */
    fun closeRunningGame() {
        val id = runningGameId ?: return
        val entry = deps.library.game(id)
        val pkg = runningPackage
        if (entry == null || pkg == null) return
        sounds.play(UiSound.CONFIRM)
        trailers.setResumed(false)
        // a frozen game can't be closed: it is unfrozen (and no longer watched) first
        deps.scope.launch {
            // already gone (it quit while Lumen was in front): nothing to close
            if (privilegedLook(pkg) == false) {
                if (runningGameId == id) endRunningGame()
                trailers.setResumed(lumenInFront)
                return@launch
            }
            deps.gamePause.end()
            closeGame(entry, pkg)
        }
    }

    private fun closeGame(entry: GameEntry, pkg: String) {
        val view = GameView(entry, deps.metadata.all.value[entry.id])
        val closed = { ok: Boolean ->
            if (ok) {
                if (runningGameId == entry.id) endRunningGame()
            } else {
                showNotice("Couldn't close ${entry.title}", "Close it from Recents.")
            }
            trailers.setResumed(lumenInFront)
        }
        if (deps.closer.canClose()) {
            deps.closer.close(view, pkg, closed)
            return
        }
        closingGame = view
        deps.scope.launch {
            delay(CLOSING_MIN_MILLIS)
            deps.processes.close(pkg)
            delay(CLOSING_SETTLE_MILLIS)
            val stillOpen = deps.processes.isRunning(pkg, runningSince) == true
            closingGame = null
            closed(!stillOpen)
        }
    }

    /** A game the home should show and focus (search picked it); the home clears it once shown. */
    var gameToShow by mutableStateOf<String?>(null)
        private set

    /** Back to the home with [gameId] selected (Selene's search: A shows the game where the search was opened). */
    fun showGameOnHome(gameId: String) {
        gameToShow = gameId
        navigator.popToRoot()
    }

    fun gameShown() {
        gameToShow = null
    }

    /** A game to move along Spotlight's row once the home shows it (Selene's Game options > Move). */
    var gameToMove by mutableStateOf<String?>(null)
        private set

    /**
     * Whether games can be moved on Spotlight: only in its last-played order, where the player's own order applies (Selene:
     * not while a tab has its own sort). Game options offers Move only then.
     */
    fun canMoveGamesOnHome(): Boolean = deps.preferences.spotlightOrder.value == SpotlightOrder.LAST_PLAYED

    /**
     * Back to Spotlight with [gameId] picked up for a move (Selene's "Move" / "Change its place on Spotlight."): All, with
     * no filter, so the order made is the one every view keeps. Left / Right move it, A drops it, B leaves it where it was.
     */
    fun moveGameOnHome(gameId: String) {
        if (!canMoveGamesOnHome()) return
        gameToMove = gameId
        if (deps.preferences.homeMode.value != HomeMode.SPOTLIGHT) setHomeMode(HomeMode.SPOTLIGHT)
        navigator.popToRoot()
    }

    fun gameMoveTaken() {
        gameToMove = null
    }

    /** Home presses (Lumen as HOME); the home closes its menu on each. */
    var homePresses by mutableIntStateOf(0)
        private set

    /**
     * The Home button: back to the home with nothing left over it. An open question is answered as B would (left up, A
     * on the home would answer it), and the home's menu closes.
     */
    fun goHome() {
        dialog?.let { open ->
            open.answer(false)
            closeDialog(open)
        }
        homePresses++
        navigator.popToRoot()
    }

    /** Whether [game] is the one still running in the background. */
    fun isRunning(game: GameEntry): Boolean = game.id == runningGameId

    /** [resume] brings the running game's task forward as it was left instead of starting it (no reload, no cover). */
    private fun startGame(game: GameEntry, resume: Boolean = false, taskId: Int? = null): Boolean =
        when (
            val result = when {
                resume && taskId != null -> deps.launcher.resumeTask(game, taskId)
                resume -> deps.launcher.resume(game)
                else -> deps.launcher.launch(game)
            }
        ) {
            LaunchResult.Started -> {
                if (runningGameId != game.id) {
                    runningSince = deps.processes.now()
                    runningPackage = game.packageName
                    runningHosted = GameExit.isHosted(game.source, game.packageName)
                    seenPlaying = false
                    lastRunState = null
                    hostedIdleSince = null
                }
                runningGameId = game.id
                awayInGame = true
                broughtBack = false
                backBeforeShownAt = null
                deps.gamePause.watch(game.packageName, game.source, game.title)
                launchedSinceResume = true
                onGameStarted()
                trailers.setResumed(false)
                deps.metadata.setPaused(true, "A game is running")
                true
            }
            is LaunchResult.Failed -> {
                trailers.setResumed(true)
                holdMusicForLaunch = false
                showNotice("Couldn't start ${game.title}", result.reason)
                false
            }
        }

    /** The game Lumen started is over (closed, or found gone): not Now playing, unfrozen, its session ended. */
    private fun endRunningGame() {
        val gone = forgetRunningGame(quickExitNotice = false) ?: return
        deps.scope.launch {
            val ended = deps.sessionTracker.onGameEnded(gone.id, deps.processes.now())
            showSessionEnded(listOfNotNull(ended))
        }
    }

    /**
     * A game Lumen stopped showing as Now playing; [quickExit] when it ended before it really started (launched at
     * [launchedAt]).
     */
    private class GoneGame(val id: String, val quickExit: Boolean, val launchedAt: Long = 0L)

    private fun forgetRunningGame(quickExitNotice: Boolean): GoneGame? {
        val id = runningGameId ?: return null
        val now = deps.processes.now()
        val beforeShown = backBeforeShownAt?.let { now - it in 0..BEFORE_SHOWN_CONFIRM_MILLIS } == true
        val quick = quickExitNotice && GameExit.endedBeforeStart(now - runningSince, beforeShown)
        backBeforeShownAt = null
        runningGameId = null
        runningPackage = null
        awayInGame = false
        windowLook?.cancel()
        deps.scope.launch { deps.gamePause.end() }
        return GoneGame(id, quick, runningSince)
    }

    /**
     * Back in Lumen: the game launched last is still Now playing only if it is still open ([GameExit.stillOpen]): what a
     * privileged backend sees, else whether it closed itself ([selfExit]), else what Android says
     * ([GameProcesses.isRunning]). A game paused by double-Home is known to be open unless something says it closed.
     * Returns the game it found gone, now forgotten.
     */
    private suspend fun lookAtRunningGame(selfExit: Boolean = false): GoneGame? {
        val id = runningGameId ?: return null
        val pkg = runningPackage ?: return null
        val seen = privilegedLook(pkg)
        if (runningGameId != id) return null
        val evidence = if (seen == null) deps.processes.isRunning(pkg, runningSince) else null
        if (GameExit.stillOpen(seen, selfExit, evidence, deps.gamePause.paused.value)) return null
        // only Lumen's return said so: A brings its task back rather than starting it afresh
        if (seen == null && evidence != false && selfExit) inferredEnd = id
        val state = lastRunState?.takeIf { seen != null }
        Log.i(TAG, "$pkg ended: privileged=$seen state=$state selfExit=$selfExit evidence=$evidence after ${deps.processes.now() - runningSince} ms")
        // "Couldn't start" only when the app itself was seen to go, not when Lumen just can't tell or the runner stays
        return forgetRunningGame(quickExitNotice = GameExit.failedToStart(state, evidence))
    }

    /**
     * What a privileged backend sees of the running game ([GameExit.privileged]); null when none can look in time. A
     * look that sees the game's own processes remembers it (a hosted game is then past its runner's library).
     */
    private suspend fun privilegedLook(pkg: String): Boolean? {
        val state = withTimeoutOrNull(PRIVILEGED_LOOK_MILLIS) { deps.processes.runState(pkg) } ?: return null
        if (pkg != runningPackage) return null
        lastRunState = state
        val open = GameExit.privileged(state, runningHosted, seenPlaying)
        if (open && (!runningHosted || state.hasChildProcess)) seenPlaying = true
        // GameNative's processes can all be gone for a moment between its steps (setup, then the game): back on its
        // library counts once it has lasted
        if (runningHosted && !open && state.hasTask) {
            val now = deps.processes.now()
            val since = hostedIdleSince ?: now.also { hostedIdleSince = it }
            return if (now - since >= HOSTED_IDLE_CONFIRM_MILLIS) false else null
        }
        hostedIdleSince = null
        return open
    }

    /** A privileged look only: the game is forgotten when a backend sees it ended, never on a guess. */
    private suspend fun lookAgain(): GoneGame? {
        val id = runningGameId ?: return null
        val pkg = runningPackage ?: return null
        val seen = privilegedLook(pkg)
        if (runningGameId != id || seen != false) return null
        Log.i(TAG, "$pkg ended: privileged look $lastRunState after ${deps.processes.now() - runningSince} ms")
        return forgetRunningGame(quickExitNotice = GameExit.failedToStart(lastRunState, null))
    }

    /** Lumen's earlier run left an open session: see [restore]. */
    private suspend fun restoreRunningGame() {
        val open = deps.sessionTracker.openSession() ?: return
        if (runningGameId != null) return
        val source = GameSource.entries.firstOrNull { it.name == open.source } ?: return
        if (deps.processes.isRunning(open.packageName, open.startedAt) != true) return
        runningGameId = open.gameId
        runningPackage = open.packageName
        runningSince = open.startedAt
        runningHosted = GameExit.isHosted(source, open.packageName)
        seenPlaying = false
        lastRunState = null
        hostedIdleSince = null
        deps.gamePause.watch(open.packageName, source, deps.library.game(open.gameId)?.title)
    }

    /**
     * Another app brought Lumen forward with an intent (Home with Lumen as the home app, Lumen's icon, the Guide fade):
     * Lumen's next return is the player's doing, not the game closing.
     */
    fun onLumenIntent() {
        if (!lumenInFront) broughtBack = true
    }

    /**
     * A window of the running game changed while it is in front. For a hosted game (GameNative) that may be its library
     * coming back after the game ended: looked at once things settle, at most once per [WINDOW_LOOK_MILLIS].
     */
    private fun onGameWindowChanged() {
        if (!runningHosted || !seenPlaying || runningGameId == null || windowLook?.isActive == true) return
        windowLook = deps.scope.launch {
            delay(WINDOW_LOOK_MILLIS)
            var gone = lookAgain()
            if (gone == null && hostedIdleSince != null) {
                // the runner looked back on its library: once more when that would count
                delay(HOSTED_IDLE_CONFIRM_MILLIS)
                gone = lookAgain()
            }
            if (gone == null) return@launch
            reportEnded(listOfNotNull(deps.sessionTracker.onGameEnded(gone.id, deps.processes.now())), gone)
        }
    }

    /**
     * While Lumen is in front with a game marked running: looked at again a moment after Lumen came back (with Android's
     * evidence: its last event can come late), then every [RUNNING_LOOK_EVERY_MILLIS] by the privileged backend alone.
     * Stops when Lumen leaves the front or no game is running.
     */
    private fun watchRunningGame() {
        runningWatch?.cancel()
        if (runningGameId == null || !lumenInFront) return
        runningWatch = deps.scope.launch {
            var first = true
            while (lumenInFront) {
                val id = runningGameId ?: return@launch
                delay(if (first) RUNNING_RECHECK_MILLIS else RUNNING_LOOK_EVERY_MILLIS)
                if (runningGameId != id || !lumenInFront) continue
                val gone = if (first) lookAtRunningGame() else lookAgain()
                first = false
                if (gone != null) reportEnded(listOfNotNull(deps.sessionTracker.onGameEnded(gone.id, deps.processes.now())), gone)
            }
        }
    }

    /**
     * Lumen is in front again: trailers may play and metadata ingest resumes. The game launched last stops counting play
     * time, and its session ends if Android says it is gone (looked at again a moment later: its last event can come late).
     */
    fun onLumenResumed() {
        lumenInFront = true
        holdMusicForLaunch = false
        launchedSinceResume = false
        launchingGame = null
        // asked before the cover goes: still up means the player saw nothing of the game
        val coverUp = deps.launchCover.covering()
        deps.launchCover.dismissNow()
        trailers.setResumed(true)
        applyMetadataPause()
        turnServiceBackOn()
        val resumedAt = deps.processes.now()
        // decided now: the flags describe this return only
        val selfExit = runningGameId != null &&
            GameExit.selfExit(deps.gamePause.paused.value, awayInGame, broughtBack, deps.frontSignals.departure())
        backBeforeShownAt = if (selfExit && coverUp) resumedAt else null
        awayInGame = false
        broughtBack = false
        deps.scope.launch {
            restore.join()
            val gone = lookAtRunningGame(selfExit)
            val ended = endedWhileAway + deps.sessionTracker.onLumenResumed(resumedAt, runningGameId)
            endedWhileAway = emptyList()
            reportEnded(ended, gone)
            watchRunningGame()
        }
    }

    /**
     * A game that ended before it really started gets one plain notice instead of the session card, and the try isn't
     * counted as play.
     */
    private fun reportEnded(ended: List<EndedSession>, gone: GoneGame?) {
        if (!lumenInFront) {
            // ended while the player is elsewhere (GameNative's library): the card waits for Lumen
            endedWhileAway = endedWhileAway + ended
            return
        }
        val failed = gone?.takeIf { it.quickExit }?.let { deps.library.game(it.id) }
        if (failed != null && gone != null) {
            showNotice("${failed.title} closed before it started", GameExit.closedEarlyHint(failed.source, failed.packageName))
            deps.scope.launch { deps.sessionTracker.onLaunchFailed(failed.id, gone.launchedAt - LAUNCH_CLOCK_SLACK_MILLIS) }
            return
        }
        showSessionEnded(ended)
    }

    /** Lumen lost the foreground: the trailer stops (the player is freed once Lumen is hidden) and media downloads wait. */
    fun onLumenPaused() {
        lumenInFront = false
        runningWatch?.cancel()
        trailers.setResumed(false)
        // media downloads wait while Lumen is away (a game, another app, the screen off) and look again on its return
        applyMetadataPause()
    }

    /**
     * Lumen is no longer visible. After a launch without the loading screen that means the game is in front (Selene's
     * GameReady); with the loading screen the chime waits until the game itself is on screen. The trailer and song
     * players are freed.
     */
    fun onLumenStopped() {
        if (launchedSinceResume) {
            launchedSinceResume = false
            if (chimeWhenStopped) sounds.play(UiSound.GAME_READY)
        }
        releaseMediaPlayers()
    }

    /** The system's memory pressure: from TRIM_MEMORY_UI_HIDDEN up, the trailer and song players are freed. */
    fun onTrimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) releaseMediaPlayers()
    }

    /** Lumen is out of sight: ExoPlayer, the trailer WebView and the song WebView go; the next trailer or song makes new ones. */
    private fun releaseMediaPlayers() {
        trailers.releasePlayer()
        music.release()
    }

    /** Selene's start-up chime, unless Settings > Sound & music turned it off (read from the stored settings: at start they may still be loading). */
    fun playBoot() {
        deps.scope.launch { if (deps.uiSettingsRepository.settings.first().startUpSound) sounds.play(UiSound.BOOT) }
    }

    /** Settings > Notifications as they are now. */
    private val notifications: NotificationSettings get() = deps.uiSettings.value.notifications

    /** A notice's or the session card's sound (Selene's `NotifySound`), unless Settings > Notifications turned it off. */
    private fun playNoticeSound(sound: UiSound) {
        if (notifications.sound) sounds.play(sound)
    }

    /** A progress card's sound: not while the cards are off, since none shows. */
    private fun playCardSound(sound: UiSound) {
        if (notifications.progressCards) playNoticeSound(sound)
    }

    fun finishOnboarding() {
        deps.preferences.setOnboardingDone()
        sounds.play(UiSound.LOGIN_SELECT)
        navigator.back()
    }

    fun setHomeMode(mode: HomeMode) {
        if (deps.preferences.homeMode.value == mode) return
        sounds.play(UiSound.OPEN_PANEL)
        deps.preferences.setHomeMode(mode)
    }

    /** A game was played and Lumen is back: Selene's "Session ended" card for the longest session just closed. */
    fun showSessionEnded(ended: List<EndedSession>) {
        if (!notifications.sessionCard) return
        val longest = ended.maxByOrNull { it.playedMillis } ?: return
        sessionCardJob?.cancel()
        sessionCardJob = deps.scope.launch {
            // Lumen may have been started again just now: the card waits briefly for the library to load.
            val known = withTimeoutOrNull(LIBRARY_WAIT_MILLIS) {
                deps.library.games.first { games -> games.any { it.id == longest.gameId } }
            }
            if (known == null) return@launch
            playNoticeSound(UiSound.NOTIFY)
            sessionCard = SessionCard(nextSessionCardId++, longest.gameId, longest.playedMillis)
            delay(notifications.time.of(SESSION_CARD_MILLIS))
            sessionCard = null
        }
    }

    /** What Settings > Back up saves: the settings as they are, the favourites and the hidden games. */
    fun currentBackup(): SettingsBackup {
        val prefs = deps.preferences
        return SettingsBackup(
            swapConfirmBack = prefs.swapConfirmBack.value,
            homeMode = prefs.homeMode.value,
            interfaceSounds = prefs.interfaceSounds.value,
            soundVolume = prefs.soundVolume.value,
            trailerSound = prefs.trailerSound.value,
            storeTrailers = prefs.storeTrailers.value,
            storeStartTab = prefs.storeStartTab.value,
            gameSongs = prefs.gameSongs.value,
            songsWithoutTrailers = prefs.songsWithoutTrailers.value,
            musicVolume = prefs.musicVolume.value,
            backgroundMusic = prefs.backgroundMusic.value,
            spotlightOrder = prefs.spotlightOrder.value,
            collectionOrder = prefs.collectionOrder.value,
            batterySaver = prefs.batterySaver.value,
            refreshPolicy = prefs.refreshPolicy.value,
            homeStartTab = prefs.homeStartTab.value,
            homeStartFilter = prefs.homeStartFilter.value,
            startUpAnimation = prefs.startUpAnimation.value,
            ui = deps.uiSettings.value,
            downloads = deps.mediaStorage.downloads.value,
            favourites = deps.library.games.value.filter { it.isFavourite }.map { it.id }.toSet(),
            hidden = deps.libraryActions.hiddenGames.value.map { it.id }.toSet(),
            emulators = deps.libraryActions.emulatorChoices.value,
            collections = collections.all.value,
            parentalPin = deps.parentalPin.read(),
            retroAchievementsUser = deps.retro.backupUsername(),
        )
    }

    /** Settings > Back up settings: a file where the user picks. */
    fun backUpSettings() {
        val name = "Lumen-backup-${java.time.LocalDate.now()}.json"
        val opened = deps.backupFiles.save(name, currentBackup().toJson()) { written ->
            if (written) showNotice("Settings backed up", "", NoticeKind.DONE) else showNotice("Nothing was saved", "Pick a place for the file to back up.")
        }
        if (!opened) showNotice("Can't save a file here", "Android's file picker isn't available.")
    }

    /** Settings > Restore settings: a backup file's settings, favourites and hidden games, applied now. */
    fun restoreSettings() {
        val opened = deps.backupFiles.open { text ->
            if (text == null) return@open
            val backup = try {
                SettingsBackup.fromJson(text, currentBackup())
            } catch (e: org.json.JSONException) {
                showNotice("That isn't a Lumen backup", "Pick the file Settings > Back up settings saved.")
                return@open
            } catch (e: IllegalArgumentException) {
                showNotice("That isn't a Lumen backup", "Pick the file Settings > Back up settings saved.")
                return@open
            }
            applyBackup(backup)
        }
        if (!opened) showNotice("Can't open a file here", "Android's file picker isn't available.")
    }

    fun applyBackup(backup: SettingsBackup) {
        val prefs = deps.preferences
        prefs.setSwapConfirmBack(backup.swapConfirmBack)
        prefs.setHomeMode(backup.homeMode)
        prefs.setInterfaceSounds(backup.interfaceSounds)
        prefs.setSoundVolume(backup.soundVolume)
        prefs.setTrailerSound(backup.trailerSound)
        prefs.setStoreTrailers(backup.storeTrailers)
        prefs.setStoreStartTab(backup.storeStartTab)
        prefs.setGameSongs(backup.gameSongs)
        prefs.setSongsWithoutTrailers(backup.songsWithoutTrailers)
        prefs.setMusicVolume(backup.musicVolume)
        prefs.setBackgroundMusic(backup.backgroundMusic)
        prefs.setSpotlightOrder(backup.spotlightOrder)
        prefs.setCollectionOrder(backup.collectionOrder)
        prefs.setBatterySaver(backup.batterySaver)
        prefs.setRefreshPolicy(backup.refreshPolicy)
        prefs.setHomeStartTab(backup.homeStartTab)
        prefs.setHomeStartFilter(backup.homeStartFilter)
        prefs.setStartUpAnimation(backup.startUpAnimation)
        collections.replaceAll(backup.collections)
        // the backup's PIN (its hash) only where none is set: a restore never replaces the PIN in use
        if (deps.parentalPin.read() == null && ParentalPin.isHash(backup.parentalPin)) {
            deps.parentalPin.write(backup.parentalPin)
            pinChanges++
        }
        deps.scope.launch {
            deps.uiSettingsRepository.update { backup.ui }
            backup.downloads?.let { saved -> deps.mediaStorage.update { saved } }
            val games = deps.library.games.value
            games.forEach { game ->
                val wanted = game.id in backup.favourites
                if (game.isFavourite != wanted) deps.libraryActions.setFavourite(game.id, wanted)
            }
            val hiddenNow = deps.libraryActions.hiddenGames.value.map { it.id }.toSet()
            val known = games.map { it.id }.toSet() + hiddenNow
            (backup.hidden - hiddenNow).filter { it in known }.forEach { deps.libraryActions.setHidden(it, true) }
            (hiddenNow - backup.hidden).forEach { deps.libraryActions.setHidden(it, false) }
            if (backup.emulators != deps.libraryActions.emulatorChoices.value) deps.libraryActions.setEmulatorChoices(backup.emulators)
            backup.retroAchievementsUser?.let { deps.retro.restoreUsername(it) }
            showNotice("Settings restored", "Favourites and hidden games follow as your games show up.", NoticeKind.DONE)
        }
    }

    /**
     * Settings > Report a problem: a short plain-text report (build, device, settings changed, game counts, what's connected,
     * the recent log) on the clipboard, then the offer to open GitHub's issues. Built only now; nothing is sent.
     */
    fun reportProblem(changedSettings: Set<String>) {
        val source = deps.problemReport
        val signedIn = deps.steam.state.value as? dev.odinportal.lumen.core.steam.SteamAccountState.SignedIn
        val state = dev.odinportal.lumen.home.report.ProblemReportState(
            settings = deps.uiSettings.value,
            changedSettings = changedSettings,
            games = deps.library.games.value,
            hiddenGames = deps.libraryActions.hiddenGames.value.size,
            steam = deps.steam.state.value,
            retro = deps.retro.state.value,
            steamGridDbKey = deps.artworkKeys.steamGridDbKey.value,
            steamWebApiKey = deps.steam.webApiKey.value,
            customArtServer = deps.artworkKeys.artServer.value != null,
            downloadAlerts = deps.gameDownloads.hasAccess(),
            shizuku = deps.privileged.state.value,
            loadingScreenService = deps.launchCover.isTurnedOn(),
            usageAccess = deps.systemActions.hasUsageAccess(),
            lumenIsHome = deps.homeAlias.isHome(),
            privateValues = profiles.book.profiles.map { it.name } +
                deps.libraryActions.hiddenGames.value.map { it.title } +
                listOfNotNull(signedIn?.accountName, signedIn?.steamId),
        )
        val report = dev.odinportal.lumen.home.report.ProblemReport.build(source.environment(), state, source.recentLog(), source.lastCrash())
        deps.systemActions.copyToClipboard("Lumen problem report", report)
        openDialog(
            ShellDialog(
                icon = LumenIcon.INFO,
                title = "Report copied",
                body = "Paste it into a new issue at ${dev.odinportal.lumen.home.report.ISSUES_LABEL}.",
                yesLabel = "Open GitHub",
                noLabel = "Close",
                warning = false,
                widthSu = ShellDialog.WIDTH,
                onYes = {
                    if (!deps.systemActions.openUrl(dev.odinportal.lumen.home.report.ISSUES_URL)) {
                        showNotice("Couldn't open the browser", dev.odinportal.lumen.home.report.ISSUES_LABEL)
                    }
                },
                onNo = { sounds.play(UiSound.BACK) },
            ),
        )
    }

    /** Settings' and the menu's Check for updates: the Update screen when there's one, else a notice. */
    fun checkForUpdates() {
        val updates = deps.updates ?: return
        if (updates.available.value != null) {
            navigate(Destination.Update)
            return
        }
        // (a check after Android's installer: the version may be the one just installed)
        showNotice("Checking for updates…", "", NoticeKind.INFO)
        deps.scope.launch {
            val status = updates.checkNow()
            val result = updateNotice(status, deps.versionName)
            when {
                result == null -> {
                    notice = null
                    navigate(Destination.Update)
                }
                status == UpdateStatus.UpToDate -> showNotice(result.title, result.body, NoticeKind.DONE)
                else -> showNotice(result.title, result.body, if (result.error) NoticeKind.ALERT else NoticeKind.INFO)
            }
        }
    }

    fun showNotice(title: String, body: String, kind: NoticeKind = NoticeKind.ALERT) {
        playNoticeSound(if (kind == NoticeKind.ALERT) UiSound.ALERT else UiSound.NOTIFY)
        noticeJob?.cancel()
        notice = Notice(nextNoticeId++, title, body, kind)
        noticeJob = deps.scope.launch {
            delay(notifications.time.of(NOTICE_MILLIS))
            notice = null
        }
    }

    /** A tap on the notice: it goes at once. */
    fun dismissNotice() {
        noticeJob?.cancel()
        noticeJob = null
        notice = null
    }

    /** Opens the game's app (GameNative or DroidDeck) to install it, with the title copied for its search. */
    fun installInProvider(game: GameEntry) {
        if (openProviderToInstall(game)) navigator.back()
    }

    /** Opens the app that installs [game] (GameNative for its Steam games) with the title on the clipboard. */
    private fun openProviderToInstall(game: GameEntry): Boolean {
        sounds.play(UiSound.CONFIRM)
        deps.systemActions.copyToClipboard("Game title", game.title)
        val app = game.source.label()
        val pkg = deps.sourceApps.packageName(game.source)
        if (pkg != null && deps.systemActions.openApp(pkg)) return true
        showNotice("Couldn't open $app", "$app is not installed or has no launcher screen.")
        return false
    }

    /** PULSE, which owns per-game CPU, GPU and fan profiles on the Odin. */
    fun openPulse() {
        sounds.play(UiSound.CONFIRM)
        if (!deps.systemActions.openApp(dev.odinportal.lumen.core.library.Integrations.PULSE_PACKAGE)) {
            showNotice("Couldn't open PULSE", "PULSE is not installed or has no screen to open.")
        }
    }

    fun signOutOfSteam() {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't sign out of Steam") { deps.steam.signOut() }
    }

    fun signOutOfRetroAchievements() {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't sign out of RetroAchievements") { deps.retro.signOut() }
    }

    /**
     * Checks the RetroAchievements username and key with RetroAchievements and keeps them; [onResult] gets null when
     * signed in, else a short reason for the sign-in page.
     */
    fun signInToRetroAchievements(username: String, key: String, onResult: (String?) -> Unit) {
        deps.scope.launch {
            val error = try {
                deps.retro.signIn(username, key)
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: IllegalArgumentException) {
                e.message ?: "Check the username and key."
            } catch (e: java.io.IOException) {
                e.message ?: dev.odinportal.lumen.core.retro.RetroAchievementsApi.UNREACHABLE
            }
            sounds.play(if (error == null) UiSound.SUCCESS else UiSound.ALERT)
            onResult(error)
        }
    }

    fun reloadSteamGames() {
        sounds.play(UiSound.CONFIRM)
        deps.steam.syncOwnedGames(force = true)
    }

    /**
     * Rescans every source and recovers art whose files are gone; a signed-in Steam account also fetches its owned games
     * when the list is old.
     */
    fun refreshLibrary() {
        deps.steam.syncOwnedGames(force = false)
        if (refreshJob?.isActive == true) return
        refreshJob = deps.scope.launch {
            try {
                deps.library.refresh()
                deps.metadata.recoverMissingArt()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice("Library refresh failed", error.message ?: error::class.java.simpleName)
            }
        }
    }

    /** [sound] null: the caller played its own (a switch in Game options plays Selene's Key). */
    fun setFavourite(game: GameEntry, favourite: Boolean, sound: UiSound? = UiSound.CONFIRM) {
        sound?.let(sounds::play)
        runLibraryAction("Couldn't update ${game.title}") { deps.libraryActions.setFavourite(game.id, favourite) }
    }

    fun setHidden(game: GameEntry, hidden: Boolean, sound: UiSound? = UiSound.CONFIRM) {
        sound?.let(sounds::play)
        runLibraryAction("Couldn't update ${game.title}") { deps.libraryActions.setHidden(game.id, hidden) }
    }

    /** The player's own name for [game] (Game options > Rename); a blank [name] gives the found name back. */
    fun renameGame(game: GameEntry, name: String) {
        runLibraryAction("Couldn't rename ${game.title}") { deps.libraryActions.setCustomTitle(game.id, name) }
    }

    /** Takes [game] out of the library (Game options > Remove from library); Settings > Hidden games puts it back. */
    fun removeFromLibrary(game: GameEntry) {
        runLibraryAction("Couldn't remove ${game.title}") { deps.libraryActions.setRemoved(game.id, true) }
    }

    /** Puts a removed game back in the library (Settings > Hidden games). */
    fun restoreToLibrary(game: GameEntry) {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't restore ${game.title}") { deps.libraryActions.setRemoved(game.id, false) }
    }

    /**
     * Lumen's library folder in one action ([dev.odinportal.lumen.core.library.LibraryFolders]): with it already granted,
     * sources without a folder get theirs at once; otherwise the picker opens on the suggested folder (`Documents/Lumen`,
     * made ready), so Use this folder and Allow are all it takes.
     */
    fun setUpLibraryFolder() {
        sounds.play(UiSound.CONFIRM)
        deps.scope.launch {
            val reused = try {
                deps.libraryActions.useLibraryFolder()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (reused != null) {
                deps.libraryActions.libraryFolder.value?.let { libraryFolderReady(reused, it) }
                refreshLibrary()
            } else {
                pickLibraryFolderAt(deps.libraryActions.suggestedLibraryFolder())
            }
        }
    }

    /** Settings' Library folder row: always the picker, on the current library folder or the suggested one. */
    fun pickLibraryFolder() {
        sounds.play(UiSound.CONFIRM)
        deps.scope.launch {
            val current = deps.libraryActions.libraryFolder.value
            pickLibraryFolderAt(current?.let(::pickerStart) ?: deps.libraryActions.suggestedLibraryFolder())
        }
    }

    private fun pickLibraryFolderAt(initialUri: String?) {
        pickFolder(initialUri, sound = false, successSound = false) { treeUri ->
            libraryFolderReady(deps.libraryActions.setLibraryFolder(treeUri), treeUri)
        }
    }

    private fun libraryFolderReady(setup: LibraryFolderSetup, libraryFolder: String) {
        val label = treeFolderLabel(libraryFolder)
        val names = listOfNotNull(
            "GameNative".takeIf { setup.gameNative },
            "DroidDeck".takeIf { setup.droidDeck },
            "ROMs".takeIf { setup.roms },
        )
        val body = when (names.size) {
            0 -> label
            1 -> "${names[0]} uses $label."
            else -> "${names.dropLast(1).joinToString(", ")} and ${names.last()} use $label."
        }
        showNotice("Library folder ready", body, NoticeKind.DONE)
    }

    fun clearLibraryFolder() {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't clear the folder") { deps.libraryActions.clearLibraryFolder() }
    }

    /** GameNative's Frontend Sync folder by hand; the picker opens on the current one, else the library folder. */
    fun pickGameNativeFolder() {
        pickSourceFolder(deps.libraryActions.gameNativeFolder.value) { treeUri -> deps.libraryActions.setGameNativeSyncFolder(treeUri) }
    }

    fun pickDroidDeckFolder() {
        pickSourceFolder(deps.libraryActions.droidDeckFolder.value) { treeUri -> deps.libraryActions.setDroidDeckFolder(treeUri) }
    }

    /** The emulator for every ROM of the system [systemId]; null: the first installed. The library follows. */
    fun setSystemEmulator(systemId: String, packageName: String?) {
        runLibraryAction("Couldn't change the emulator") { deps.libraryActions.setSystemEmulator(systemId, packageName) }
    }

    /** Settings > Reset: every system back to its first installed emulator (each game's own choice stays). */
    fun clearSystemEmulators() {
        val choices = deps.libraryActions.emulatorChoices.value
        if (choices.systems.isEmpty()) return
        runLibraryAction("Couldn't change the emulator") { deps.libraryActions.setEmulatorChoices(choices.copy(systems = emptyMap())) }
    }

    /** [game]'s own emulator (Game options > Play with); null: its system's default. The library follows. */
    fun setGameEmulator(game: GameEntry, packageName: String?) {
        runLibraryAction("Couldn't change the emulator") { deps.libraryActions.setGameEmulator(game.id, packageName) }
    }

    /**
     * Settings > Import from ES-DE: the picker opens on ES-DE's folder; its favourites and hidden games are added to the
     * ROMs Lumen has (matched by system and file name). Nothing is taken away, and play history is never touched.
     */
    fun importFromEsDe() {
        sounds.play(UiSound.CONFIRM)
        deps.scope.launch {
            val initial = runCatching { deps.libraryActions.suggestedEsDeFolder() }.getOrNull()
            pickFolder(initial, refresh = false, sound = false, successSound = false) { treeUri ->
                val result = deps.libraryActions.importEsDe(treeUri)
                val notice = esDeImportNotice(result)
                showNotice(notice.title, notice.body, if (notice.error) NoticeKind.ALERT else NoticeKind.DONE)
            }
        }
    }

    /** The ROMs folder: a folder per system (nes, snes, psx...), ES-DE's layout; the picker opens on an ES-DE folder found. */
    fun pickRomsFolder() {
        sounds.play(UiSound.CONFIRM)
        deps.scope.launch {
            val initial = deps.libraryActions.romsFolder.value?.let(::pickerStart)
                ?: deps.libraryActions.suggestedRomsFolder()
                ?: deps.libraryActions.libraryFolder.value?.let(::pickerStart)
            pickFolder(initial, sound = false) { treeUri -> deps.libraryActions.setRomsFolder(treeUri) }
        }
    }

    private fun pickSourceFolder(current: String?, store: suspend (String) -> Unit) {
        val initial = (current ?: deps.libraryActions.libraryFolder.value)?.let(::pickerStart)
        pickFolder(initial, store = store)
    }

    /** Where the picker opens to show a stored folder; null for one it can't name. */
    private fun pickerStart(location: String): String? =
        runCatching { SafLocation.pickerStart(location.toUri()).toString() }.getOrNull()

    fun clearRomsFolder() {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't clear the folder") { deps.libraryActions.clearRomsFolder() }
    }

    fun clearDroidDeckFolder() {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't clear the folder") { deps.libraryActions.clearDroidDeckFolder() }
    }

    fun clearGameNativeFolder() {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't clear the folder") { deps.libraryActions.clearGameNativeSyncFolder() }
    }

    /** Selene's "Your wallpapers" folder: its pictures join the background picker. */
    fun pickWallpapersFolder() {
        pickFolder(refresh = false) { treeUri -> deps.ownWallpapers.setFolder(treeUri) }
    }

    /** No own wallpapers any more; a background that was one of them goes back to the theme's own. */
    fun clearWallpapersFolder() {
        sounds.play(UiSound.CONFIRM)
        runLibraryAction("Couldn't clear the folder") {
            deps.ownWallpapers.clearFolder()
        }
    }

    /**
     * Selene's wallpaper shuffle (`Profiles.ShuffleWallpaper`): once per start for each person, another of their own
     * wallpapers when "Shuffle my wallpapers" is on and [current] is one of them; null keeps [current].
     */
    private suspend fun shuffledWallpaper(profileId: String?, current: String?): String? {
        if (current == null || !SeleneWallpapers.isOwn(current)) return null
        if (!deps.uiSettingsRepository.settings.first().shuffleWallpapers) return null
        if (!WallpaperShuffle.shuffled.add(profileId.orEmpty())) return null
        return SeleneWallpapers.shuffled(current, deps.ownWallpapers.pictures())
    }

    private fun pickFolder(
        initialUri: String? = null,
        refresh: Boolean = true,
        sound: Boolean = true,
        successSound: Boolean = true,
        store: suspend (String) -> Unit,
    ) {
        if (sound) sounds.play(UiSound.CONFIRM)
        val opened = deps.folderPicker.pickFolder(initialUri) { treeUri ->
            runLibraryAction("Couldn't use that folder") {
                store(treeUri)
                if (successSound) sounds.play(UiSound.SUCCESS)
                if (refresh) refreshLibrary()
            }
        }
        if (!opened) showNotice("Couldn't open the folder picker", "This device has no screen for choosing folders.")
    }

    private fun runLibraryAction(failureTitle: String, action: suspend () -> Unit) {
        deps.scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice(failureTitle, error.message ?: error::class.java.simpleName)
            }
        }
    }

    /**
     * Saves the SteamGridDB key, or removes it with null, then reports success to [onResult]. After a save every game
     * still without art is fetched again.
     */
    fun setSteamGridDbKey(key: String?, onResult: (Boolean) -> Unit = {}) {
        deps.scope.launch {
            try {
                deps.artworkKeys.setSteamGridDbKey(key)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice(if (key == null) "Couldn't remove the key" else "Couldn't save the key", error.message ?: error::class.java.simpleName)
                onResult(false)
                return@launch
            }
            if (key != null) {
                val metadata = deps.metadata.all.value
                val missingArt = deps.library.games.value.filter { metadata[it.id].missesArt() }.map { it.id }
                deps.metadata.requestIngest(missingArt, force = true)
                sounds.play(UiSound.SUCCESS)
            } else {
                sounds.play(UiSound.CONFIRM)
            }
            onResult(true)
        }
    }

    /**
     * Saves the player's own Steam Web API key, or removes it with null, then reports success to [onResult]. The owned
     * games are fetched again with it, and the achievements hub reads every game again when next opened.
     */
    fun setSteamWebApiKey(key: String?, onResult: (Boolean) -> Unit = {}) {
        deps.scope.launch {
            try {
                deps.steam.setWebApiKey(key)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice(if (key == null) "Couldn't remove the key" else "Couldn't save the key", error.message ?: error::class.java.simpleName)
                onResult(false)
                return@launch
            }
            achievementsHub.forget()
            sounds.play(if (key != null) UiSound.SUCCESS else UiSound.CONFIRM)
            onResult(true)
        }
    }

    /**
     * Saves the artwork server address, or removes it with null, then reports success to [onResult]. After a save every
     * game still without art is fetched again, as after saving a key.
     */
    fun setArtServer(url: String?, onResult: (Boolean) -> Unit = {}) {
        deps.scope.launch {
            try {
                deps.artworkKeys.setArtServer(url)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showNotice(if (url == null) "Couldn't turn off the artwork server" else "Couldn't save the address", error.message ?: error::class.java.simpleName)
                onResult(false)
                return@launch
            }
            if (url != null) {
                val metadata = deps.metadata.all.value
                val missingArt = deps.library.games.value.filter { metadata[it.id].missesArt() }.map { it.id }
                deps.metadata.requestIngest(missingArt, force = true)
                sounds.play(UiSound.SUCCESS)
            } else {
                sounds.play(UiSound.CONFIRM)
            }
            onResult(true)
        }
    }

    /** A game the key can add art to: no metadata yet, or no cover, background or logo (SteamGridDB fills those gaps). */
    private fun GameMetadata?.missesArt(): Boolean =
        this == null || coverUri == null || heroUri == null || logoUri == null

    fun updateSettings(transform: (UiSettings) -> UiSettings) {
        deps.scope.launch { deps.uiSettingsRepository.update(transform) }
    }

    fun openSystemScreen(open: () -> Boolean) {
        sounds.play(UiSound.CONFIRM)
        if (!open()) showNotice("Couldn't open Android settings", "This device has no screen for that setting.")
    }

    fun openApp(packageName: String, label: String) {
        sounds.play(UiSound.CONFIRM)
        if (!deps.systemActions.openApp(packageName)) showNotice("Couldn't open $label", "$label is not installed or has no launcher screen.")
    }

    companion object {
        /** Selene holds the session card 8 s. */
        const val SESSION_CARD_MILLIS = 8_000L

        /** Selene's closing screen: up at least this long, then it fades once the game is gone. */
        private const val CLOSING_MIN_MILLIS = 900L
        private const val CLOSING_SETTLE_MILLIS = 650L

        /** The game's last activity event can land a moment after Lumen is back: looked at again after this. */
        private const val RUNNING_RECHECK_MILLIS = 1_500L

        /** While Lumen is in front with a game marked running, a privileged backend looks at it this often. */
        private const val RUNNING_LOOK_EVERY_MILLIS = 5_000L

        /** A privileged look slower than this tells nothing (Shizuku still connecting, a busy system). */
        private const val PRIVILEGED_LOOK_MILLIS = 1_500L

        /** A hosted game's window changed: looked at once the runner has settled. */
        private const val WINDOW_LOOK_MILLIS = 1_500L

        /** A hosted game's runner seen without the game's processes this long is back on its library. */
        private const val HOSTED_IDLE_CONFIRM_MILLIS = 3_000L

        private const val TAG = "LumenExit"

        /**
         * Lumen back by itself over a launch the loading screen still hid: an end confirmed within this (GameNative's
         * task can outlive its finish by a moment, and the next look is 1.5 s on) is a launch that closed before it started.
         */
        private const val BEFORE_SHOWN_CONFIRM_MILLIS = 10_000L

        /** The launcher stamps a session a moment before Lumen notes the launch: a failed try's session starts this early. */
        private const val LAUNCH_CLOCK_SLACK_MILLIS = 2_000L
        private const val LIBRARY_WAIT_MILLIS = 5_000L

        const val NOTICE_MILLIS = 6_000L
        private const val RIGHT_STICK_DEAD_ZONE = 0.2f

        /** Selene's ProgressToast: a card stays up at least 3 s, and 1.1 s once its task is done. */
        const val DOWNLOAD_CARD_MIN_SHOWN_MILLIS = 3_000L
        const val DOWNLOAD_CARD_AFTER_DONE_MILLIS = 1_100L
        const val DOWNLOAD_CARD_TITLE = "Game media"
        private const val PROVIDER_CARD_AFTER_DONE_MILLIS = 6_000L
        // GameNative's last progress before it goes back to "Connected" (it shows whole percents, throttled)
        private const val DOWNLOAD_DONE_PERCENT = 95

        const val GAME_ART_ABOUT = "Covers, backgrounds, logos and screenshots · a few MB per game"

        fun trailersAbout(cache: TrailerCacheSize): String =
            if (cache == TrailerCacheSize.OFF) "Streamed while you browse · nothing kept" else "Streamed while you browse · cached up to ${cache.label()}"
    }
}

fun TrailerCacheSize.label(): String = when (this) {
    TrailerCacheSize.OFF -> "Off"
    TrailerCacheSize.MB_150 -> "150 MB"
    TrailerCacheSize.MB_300 -> "300 MB"
    TrailerCacheSize.GB_1 -> "1 GB"
}

/** Storage in Selene's words: "1.2 GB", "340 MB", "4.5 MB". */
fun formatBytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return when {
        mb >= 1024 -> String.format(Locale.US, "%.1f GB", mb / 1024)
        mb >= 10 -> "${mb.toLong()} MB"
        mb >= 0.1 -> String.format(Locale.US, "%.1f MB", mb)
        else -> "0 MB"
    }
}

/** The session card's game ([gameId]) and how long this session was. */
data class SessionCard(val id: Long, val gameId: String, val playedMillis: Long)

/** The people whose wallpaper was shuffled since Lumen started (the process, not each screen rebuild). */
private object WallpaperShuffle {
    val shuffled: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())
}
