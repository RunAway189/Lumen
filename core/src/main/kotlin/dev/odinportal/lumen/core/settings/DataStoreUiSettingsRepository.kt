package dev.odinportal.lumen.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.odinportal.lumen.core.library.EmulatorChoices
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Non-visual app state that lives next to [UiSettings] in the same preferences file. */
data class AppPreferences(
    val gameNativeTreeUri: String? = null,
    val droidDeckTreeUri: String? = null,
    /** Tree URI of the folder with the user's own wallpapers (Selene's "Your wallpapers"), or null when none is chosen. */
    val wallpapersTreeUri: String? = null,
    /** Tree URI of the ROMs folder (a folder per system, ES-DE's layout), or null when none is chosen. */
    val romsTreeUri: String? = null,
    /** Tree URI of Lumen's library folder (its gamenative, droiddeck and roms folders), or null before it's set up. */
    val libraryTreeUri: String? = null,
    val onboardingDone: Boolean = false,
    /** Folder grants Android still held were matched to the folders once ([dev.odinportal.lumen.core.library.LibraryFolders.adopt]). */
    val heldGrantsAdopted: Boolean = false,
)

internal val Context.lumenPreferences: DataStore<Preferences> by preferencesDataStore(
    name = "lumen_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class DataStoreUiSettingsRepository(private val context: Context) : UiSettingsRepository {
    private val store: DataStore<Preferences> get() = context.applicationContext.lumenPreferences

    override val settings: Flow<UiSettings> = store.data.map { it.toUiSettings() }.distinctUntilChanged()

    val appPreferences: Flow<AppPreferences> = store.data.map { it.toAppPreferences() }.distinctUntilChanged()

    val mediaDownloads: Flow<MediaDownloads> = store.data.map { it.toMediaDownloads() }.distinctUntilChanged()

    /** Which emulator plays each system and game the player chose one for. */
    val emulatorChoices: Flow<EmulatorChoices> = store.data.map { it.toEmulatorChoices() }.distinctUntilChanged()

    suspend fun currentEmulatorChoices(): EmulatorChoices = emulatorChoices.first()

    suspend fun updateEmulatorChoices(transform: (EmulatorChoices) -> EmulatorChoices) {
        store.edit { prefs ->
            val next = transform(prefs.toEmulatorChoices())
            prefs[Keys.EMULATOR_SYSTEMS] = EmulatorChoices.encode(next.systems)
            prefs[Keys.EMULATOR_GAMES] = EmulatorChoices.encode(next.games)
        }
    }

    override suspend fun update(transform: (UiSettings) -> UiSettings) {
        store.edit { prefs -> prefs.write(transform(prefs.toUiSettings())) }
    }

    suspend fun currentAppPreferences(): AppPreferences = appPreferences.first()

    suspend fun setGameNativeTreeUri(uri: String?) {
        store.edit { prefs ->
            if (uri == null) prefs.remove(Keys.GAMENATIVE_TREE_URI) else prefs[Keys.GAMENATIVE_TREE_URI] = uri
        }
    }


    suspend fun setDroidDeckTreeUri(uri: String?) {
        store.edit { prefs ->
            if (uri == null) prefs.remove(Keys.DROIDDECK_TREE_URI) else prefs[Keys.DROIDDECK_TREE_URI] = uri
        }
    }

    suspend fun setRomsTreeUri(uri: String?) {
        store.edit { prefs ->
            if (uri == null) prefs.remove(Keys.ROMS_TREE_URI) else prefs[Keys.ROMS_TREE_URI] = uri
        }
    }

    suspend fun setLibraryTreeUri(uri: String?) {
        store.edit { prefs ->
            if (uri == null) prefs.remove(Keys.LIBRARY_TREE_URI) else prefs[Keys.LIBRARY_TREE_URI] = uri
        }
    }

    suspend fun setWallpapersTreeUri(uri: String?) {
        store.edit { prefs ->
            if (uri == null) prefs.remove(Keys.WALLPAPERS_TREE_URI) else prefs[Keys.WALLPAPERS_TREE_URI] = uri
        }
    }

    suspend fun setHeldGrantsAdopted(done: Boolean) {
        store.edit { prefs -> prefs[Keys.HELD_GRANTS_ADOPTED] = done }
    }

    suspend fun setOnboardingDone(done: Boolean) {
        store.edit { prefs -> prefs[Keys.ONBOARDING_DONE] = done }
    }

    suspend fun updateMediaDownloads(transform: (MediaDownloads) -> MediaDownloads) {
        store.edit { prefs ->
            val next = transform(prefs.toMediaDownloads())
            prefs[Keys.MEDIA_CONSENT] = next.consent.name
            prefs[Keys.MEDIA_GAME_ART] = next.gameArt
            prefs[Keys.MEDIA_TRAILERS] = next.trailers
            prefs[Keys.TRAILER_CACHE] = next.trailerCache.name
        }
    }

    private fun Preferences.toUiSettings(): UiSettings {
        val defaults = UiSettings()
        return UiSettings(
            uiSize = enumOrDefault(this[Keys.UI_SIZE], defaults.uiSize),
            textSize = enumOrDefault(this[Keys.TEXT_SIZE], defaults.textSize),
            reducedMotion = this[Keys.REDUCED_MOTION] ?: defaults.reducedMotion,
            oledBlack = this[Keys.OLED_BLACK] ?: defaults.oledBlack,
            highContrast = this[Keys.HIGH_CONTRAST] ?: defaults.highContrast,
            batteryPercent = this[Keys.BATTERY_PERCENT] ?: defaults.batteryPercent,
            clock24Hour = this[Keys.CLOCK_24_HOUR],
            themeId = this[Keys.THEME] ?: defaults.themeId,
            wallpaper = this[Keys.WALLPAPER]?.takeIf { it.isNotEmpty() },
            homeBackground = enumOrDefault(this[Keys.HOME_BACKGROUND], defaults.homeBackground),
            shuffleWallpapers = this[Keys.SHUFFLE_WALLPAPERS] ?: defaults.shuffleWallpapers,
            startUpSound = this[Keys.START_UP_SOUND] ?: defaults.startUpSound,
            spotlight = toSpotlightSettings(),
            library = toLibrarySettings(),
            notifications = toNotificationSettings(),
        )
    }

    private fun Preferences.toSpotlightSettings(): SpotlightSettings {
        val d = SpotlightSettings()
        return SpotlightSettings(
            capturesCard = this[Keys.CARD_CAPTURES] ?: d.capturesCard,
            activityCard = this[Keys.CARD_ACTIVITY] ?: d.activityCard,
            surpriseCard = this[Keys.CARD_SURPRISE] ?: d.surpriseCard,
            newsCard = this[Keys.CARD_NEWS] ?: d.newsCard,
            storeCard = this[Keys.CARD_STORE] ?: d.storeCard,
            cardPictures = this[Keys.CARD_PICTURES] ?: d.cardPictures,
            trailerDelay = enumOrDefault(this[Keys.TRAILER_DELAY], d.trailerDelay),
            idleScreen = enumOrDefault(this[Keys.IDLE_SCREEN], d.idleScreen),
            backgroundShade = (this[Keys.BACKGROUND_SHADE] ?: d.backgroundShade).coerceIn(0, 100),
        )
    }

    private fun Preferences.toLibrarySettings(): LibrarySettings {
        val d = LibrarySettings()
        return LibrarySettings(
            trailers = this[Keys.LIBRARY_TRAILERS] ?: d.trailers,
            genres = this[Keys.LIBRARY_GENRES] ?: d.genres,
            achievements = this[Keys.LIBRARY_ACHIEVEMENTS] ?: d.achievements,
        )
    }

    private fun Preferences.toNotificationSettings(): NotificationSettings {
        val d = NotificationSettings()
        return NotificationSettings(
            sessionCard = this[Keys.SESSION_CARD] ?: d.sessionCard,
            progressCards = this[Keys.PROGRESS_CARDS] ?: d.progressCards,
            sound = this[Keys.NOTIFICATION_SOUND] ?: d.sound,
            time = enumOrDefault(this[Keys.NOTIFICATION_TIME], d.time),
            updateChecks = this[Keys.UPDATE_CHECKS] ?: d.updateChecks,
        )
    }

    private fun Preferences.toAppPreferences() = AppPreferences(
        gameNativeTreeUri = this[Keys.GAMENATIVE_TREE_URI],
        droidDeckTreeUri = this[Keys.DROIDDECK_TREE_URI],
        wallpapersTreeUri = this[Keys.WALLPAPERS_TREE_URI],
        romsTreeUri = this[Keys.ROMS_TREE_URI],
        libraryTreeUri = this[Keys.LIBRARY_TREE_URI],
        onboardingDone = this[Keys.ONBOARDING_DONE] ?: false,
        heldGrantsAdopted = this[Keys.HELD_GRANTS_ADOPTED] ?: false,
    )

    private fun Preferences.toEmulatorChoices() = EmulatorChoices(
        systems = EmulatorChoices.decode(this[Keys.EMULATOR_SYSTEMS]),
        games = EmulatorChoices.decode(this[Keys.EMULATOR_GAMES]),
    )

    private fun Preferences.toMediaDownloads(): MediaDownloads {
        val defaults = MediaDownloads()
        return MediaDownloads(
            consent = enumOrDefault(this[Keys.MEDIA_CONSENT], defaults.consent),
            gameArt = this[Keys.MEDIA_GAME_ART] ?: defaults.gameArt,
            trailers = this[Keys.MEDIA_TRAILERS] ?: defaults.trailers,
            trailerCache = enumOrDefault(this[Keys.TRAILER_CACHE], defaults.trailerCache),
        )
    }

    private fun MutablePreferences.write(settings: UiSettings) {
        this[Keys.UI_SIZE] = settings.uiSize.name
        this[Keys.TEXT_SIZE] = settings.textSize.name
        this[Keys.REDUCED_MOTION] = settings.reducedMotion
        this[Keys.OLED_BLACK] = settings.oledBlack
        this[Keys.HIGH_CONTRAST] = settings.highContrast
        this[Keys.BATTERY_PERCENT] = settings.batteryPercent
        settings.clock24Hour.let { if (it == null) remove(Keys.CLOCK_24_HOUR) else this[Keys.CLOCK_24_HOUR] = it }
        this[Keys.THEME] = settings.themeId
        this[Keys.WALLPAPER] = settings.wallpaper.orEmpty()
        this[Keys.HOME_BACKGROUND] = settings.homeBackground.name
        this[Keys.SHUFFLE_WALLPAPERS] = settings.shuffleWallpapers
        this[Keys.START_UP_SOUND] = settings.startUpSound
        val spotlight = settings.spotlight
        this[Keys.CARD_CAPTURES] = spotlight.capturesCard
        this[Keys.CARD_ACTIVITY] = spotlight.activityCard
        this[Keys.CARD_SURPRISE] = spotlight.surpriseCard
        this[Keys.CARD_NEWS] = spotlight.newsCard
        this[Keys.CARD_STORE] = spotlight.storeCard
        this[Keys.CARD_PICTURES] = spotlight.cardPictures
        this[Keys.TRAILER_DELAY] = spotlight.trailerDelay.name
        this[Keys.IDLE_SCREEN] = spotlight.idleScreen.name
        this[Keys.BACKGROUND_SHADE] = spotlight.backgroundShade.coerceIn(0, 100)
        this[Keys.LIBRARY_TRAILERS] = settings.library.trailers
        this[Keys.LIBRARY_GENRES] = settings.library.genres
        this[Keys.LIBRARY_ACHIEVEMENTS] = settings.library.achievements
        val notifications = settings.notifications
        this[Keys.SESSION_CARD] = notifications.sessionCard
        this[Keys.PROGRESS_CARDS] = notifications.progressCards
        this[Keys.NOTIFICATION_SOUND] = notifications.sound
        this[Keys.NOTIFICATION_TIME] = notifications.time.name
        this[Keys.UPDATE_CHECKS] = notifications.updateChecks
    }

    private inline fun <reified E : Enum<E>> enumOrDefault(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    private object Keys {
        val UI_SIZE = stringPreferencesKey("ui_size")
        val THEME = stringPreferencesKey("theme")
        val WALLPAPER = stringPreferencesKey("wallpaper")
        val HOME_BACKGROUND = stringPreferencesKey("home_background")
        val SHUFFLE_WALLPAPERS = booleanPreferencesKey("shuffle_wallpapers")
        val WALLPAPERS_TREE_URI = stringPreferencesKey("wallpapers_tree_uri")
        val ROMS_TREE_URI = stringPreferencesKey("roms_tree_uri")
        val LIBRARY_TREE_URI = stringPreferencesKey("library_tree_uri")
        val HELD_GRANTS_ADOPTED = booleanPreferencesKey("held_grants_adopted")
        val TEXT_SIZE = stringPreferencesKey("text_size")
        val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
        val OLED_BLACK = booleanPreferencesKey("oled_black")
        val HIGH_CONTRAST = booleanPreferencesKey("high_contrast")
        val BATTERY_PERCENT = booleanPreferencesKey("battery_percent")
        val CLOCK_24_HOUR = booleanPreferencesKey("clock_24_hour")
        val GAMENATIVE_TREE_URI = stringPreferencesKey("gamenative_tree_uri")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val DROIDDECK_TREE_URI = stringPreferencesKey("droiddeck_tree_uri")
        // a new key for 1.0 (user, 2026-12-06): downloads are on by default, and an answer to the old pre-release
        // question ("Not now") is not carried over; a choice made from 1.0 on is kept
        val MEDIA_CONSENT = stringPreferencesKey("media_consent_1_0")
        val MEDIA_GAME_ART = booleanPreferencesKey("media_game_art")
        val MEDIA_TRAILERS = booleanPreferencesKey("media_trailers")
        val TRAILER_CACHE = stringPreferencesKey("trailer_cache")
        val START_UP_SOUND = booleanPreferencesKey("start_up_sound")
        val CARD_CAPTURES = booleanPreferencesKey("spotlight_card_captures")
        val CARD_ACTIVITY = booleanPreferencesKey("spotlight_card_activity")
        val CARD_SURPRISE = booleanPreferencesKey("spotlight_card_surprise")
        val CARD_NEWS = booleanPreferencesKey("spotlight_card_news")
        val CARD_STORE = booleanPreferencesKey("spotlight_card_store")
        val CARD_PICTURES = booleanPreferencesKey("spotlight_card_pictures")
        val TRAILER_DELAY = stringPreferencesKey("spotlight_trailer_delay")
        val IDLE_SCREEN = stringPreferencesKey("spotlight_idle_screen")
        val BACKGROUND_SHADE = intPreferencesKey("spotlight_background_shade")
        val LIBRARY_TRAILERS = booleanPreferencesKey("library_trailers")
        val LIBRARY_GENRES = booleanPreferencesKey("library_genres")
        val LIBRARY_ACHIEVEMENTS = booleanPreferencesKey("library_achievements")
        val SESSION_CARD = booleanPreferencesKey("notify_session_card")
        val PROGRESS_CARDS = booleanPreferencesKey("notify_progress_cards")
        val NOTIFICATION_SOUND = booleanPreferencesKey("notify_sound")
        val NOTIFICATION_TIME = stringPreferencesKey("notify_time")
        val UPDATE_CHECKS = booleanPreferencesKey("notify_update_checks")
        val EMULATOR_SYSTEMS = stringSetPreferencesKey("emulator_systems")
        val EMULATOR_GAMES = stringSetPreferencesKey("emulator_games")
    }
}
