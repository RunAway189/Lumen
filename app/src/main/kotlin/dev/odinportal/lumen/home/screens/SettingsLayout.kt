package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.core.library.Emulation
import dev.odinportal.lumen.home.ui.LumenIcon
import dev.odinportal.lumen.home.ui.SettingsItem

/**
 * Selene's settings groups (`SettingsScreen.Listed` and its icons): Search and Changed, then the groups that hold Lumen
 * settings.
 */
enum class SettingsGroup(val label: String, val icon: LumenIcon) {
    SEARCH("Search", LumenIcon.SEARCH),
    CHANGED("Changed", LumenIcon.HISTORY),
    START_UP("Start-up", LumenIcon.START_UP),
    SPOTLIGHT("Spotlight", LumenIcon.HOME),
    LIBRARY("Library", LumenIcon.COLLECTION),
    NOTIFICATIONS("Notifications", LumenIcon.NOTIFICATIONS),
    SOUND("Sound & music", LumenIcon.SOUND),
    LOOK("Look", LumenIcon.THEME),
    GAMES("Games", LumenIcon.EMULATION),
    ADVANCED("Advanced", LumenIcon.BUILD),
    ;

    /** A group of settings rows (not Search or Changed, which gather them). */
    val holdsSettings: Boolean get() = this != SEARCH && this != CHANGED

    /** The group row's focus key (and test tag). */
    val key: String get() = GROUP_KEY_PREFIX + name.lowercase()

    companion object {
        const val GROUP_KEY_PREFIX = "settings_group:"

        fun fromKey(key: String?): SettingsGroup? =
            if (key == null || !key.startsWith(GROUP_KEY_PREFIX)) null else entries.firstOrNull { it.key == key }
    }
}

/** A run of rows in a group under [title] (no heading when null), in Selene's order (`SettingsScreen.Sections`). */
class SettingsSection(val title: String?, val keys: List<String>)

/** Where every Lumen setting lives: its group, and the section within it. A row not listed here goes under Advanced > More. */
val SETTINGS_LAYOUT: Map<SettingsGroup, List<SettingsSection>> = linkedMapOf(
    SettingsGroup.START_UP to listOf(
        SettingsSection(
            null,
            listOf(
                "use_as_home", "home_view", SettingsKeys.HOME_START_TAB, SettingsKeys.HOME_START_FILTER, SettingsKeys.WHO_AT_START,
                SettingsKeys.START_UP_ANIMATION, SettingsKeys.START_UP_SOUND,
            ),
        ),
    ),
    SettingsGroup.SPOTLIGHT to listOf(
        SettingsSection(
            "Row",
            listOf(
                "spotlight_order", SpotlightSettingsKeys.BACKGROUND_SHADE,
                SpotlightSettingsKeys.IDLE_SCREEN,
            ),
        ),
        SettingsSection("Cards", SpotlightSettingsKeys.CARDS + SpotlightSettingsKeys.CARD_PICTURES),
        SettingsSection("Trailers", listOf(SpotlightSettingsKeys.TRAILER_DELAY)),
    ),
    SettingsGroup.LIBRARY to listOf(
        SettingsSection(null, listOf(SettingsKeys.COLLECTION_ORDER, LibrarySettingsKeys.TRAILERS, LibrarySettingsKeys.GENRES, LibrarySettingsKeys.ACHIEVEMENTS)),
    ),
    SettingsGroup.NOTIFICATIONS to listOf(
        SettingsSection(
            null,
            listOf(
                NotificationSettingsKeys.SESSION_CARD, NotificationSettingsKeys.PROGRESS_CARDS, "gamenative_downloads",
                NotificationSettingsKeys.UPDATE_CHECKS, NotificationSettingsKeys.SOUND, NotificationSettingsKeys.TIME,
            ),
        ),
    ),
    SettingsGroup.SOUND to listOf(
        SettingsSection("Music", listOf("music_volume", SettingsKeys.BACKGROUND_MUSIC, "game_songs", "songs_without_trailers")),
        SettingsSection(
            "Sounds",
            listOf(SettingsKeys.INTERFACE_SOUNDS, SettingsKeys.SOUND_VOLUME, SettingsKeys.TRAILER_SOUND),
        ),
    ),
    SettingsGroup.LOOK to listOf(
        SettingsSection("Background", listOf("theme", "wallpapers_folder", "wallpapers_clear", "shuffle_wallpapers", "oled_black")),
        SettingsSection("Display", listOf("ui_size", "text_size", SettingsKeys.HIGH_CONTRAST, "reduced_motion")),
        SettingsSection("Top bar", listOf(SettingsKeys.CLOCK_24_HOUR, "battery_percent")),
        SettingsSection("Art", listOf(SettingsKeys.STEAMGRIDDB_KEY, SettingsKeys.STEAMGRIDDB_REMOVE, SettingsKeys.ART_SERVER)),
    ),
    SettingsGroup.GAMES to listOf(
        SettingsSection(
            "Your library",
            listOf(
                SettingsKeys.STEAM_ACCOUNT, SettingsKeys.STEAM_WEB_API_KEY, SettingsKeys.STEAM_WEB_API_KEY_REMOVE,
                SettingsKeys.STEAM_SIGN_OUT, SettingsKeys.RA_ACCOUNT, SettingsKeys.RA_SIGN_OUT,
                SettingsKeys.GAME_SOURCES, SettingsKeys.HIDDEN_GAMES, SettingsKeys.IMPORT_ES_DE,
            ),
        ),
        // only systems with more than one emulator installed have a row
        SettingsSection("Emulators", Emulation.systems.map { SettingsKeys.emulator(it.id) }),
        SettingsSection("Collections", listOf(SettingsKeys.COLLECTIONS)),
        SettingsSection("Launching", listOf("launch_cover")),
        SettingsSection("Store", listOf(SettingsKeys.STORE_START_TAB, "store_trailers", "store_currency")),
        SettingsSection(
            "Downloads",
            listOf(
                DownloadSettingsKeys.MEDIA, DownloadSettingsKeys.GAME_ART, DownloadSettingsKeys.TRAILERS,
                DownloadSettingsKeys.TRAILER_CACHE, DownloadSettingsKeys.CLEAR,
            ),
        ),
    ),
    SettingsGroup.ADVANCED to listOf(
        SettingsSection("Help", listOf(SettingsKeys.SYSTEM_STATUS, "setup_check", "usage_access", "check_updates", SettingsKeys.REPORT_PROBLEM, "about")),
        SettingsSection("Performance", listOf("battery_saver", "refresh_rate")),
        SettingsSection("Controls", listOf("swap_ab")),
        SettingsSection("Backup", listOf("back_up", "restore")),
        SettingsSection("Reset", listOf(SettingsKeys.RESET)),
    ),
)

private val LISTED_KEYS: Set<String> = SETTINGS_LAYOUT.values.flatMap { sections -> sections.flatMap { it.keys } }.toSet()

/** The group a setting row lives in (Advanced for a row not listed). */
fun settingsGroupOf(key: String): SettingsGroup =
    SETTINGS_LAYOUT.entries.firstOrNull { (_, sections) -> sections.any { key in it.keys } }?.key ?: SettingsGroup.ADVANCED

/** The section a setting row lives in, if its group has sections. */
fun settingsSectionOf(key: String): String? =
    SETTINGS_LAYOUT.values.firstNotNullOfOrNull { sections -> sections.firstOrNull { key in it.keys } }?.title ?: if (key in LISTED_KEYS) null else MORE

private const val MORE = "More"

/**
 * [group]'s rows from [items] (every setting, no headings): each section's heading over the rows it has. Changed holds the
 * rows in [changed], under the name of the group each is in; Search has no rows.
 */
fun settingsRowsFor(group: SettingsGroup, items: List<SettingsItem>, changed: Set<String> = emptySet()): List<SettingsItem> {
    if (group == SettingsGroup.SEARCH) return emptyList()
    if (group == SettingsGroup.CHANGED) {
        if (changed.isEmpty()) return emptyList()
        return SettingsGroup.entries.flatMap { home ->
            val rows = if (home == SettingsGroup.CHANGED) emptyList() else settingsRowsFor(home, items).filter { it !is SettingsItem.Header && it.key in changed }
            if (rows.isEmpty()) emptyList() else listOf(SettingsItem.Header(home.label)) + rows
        }
    }
    val byKey = items.associateBy { it.key }
    val rows = SETTINGS_LAYOUT[group].orEmpty().flatMap { section ->
        val present = section.keys.mapNotNull(byKey::get)
        if (present.isEmpty()) emptyList() else listOfNotNull(section.title?.let { SettingsItem.Header(it) }) + present
    }
    if (group != SettingsGroup.ADVANCED) return rows
    val unlisted = items.filter { it.key !in LISTED_KEYS && it !is SettingsItem.Header }
    return if (unlisted.isEmpty()) rows else rows + SettingsItem.Header(MORE) + unlisted
}
