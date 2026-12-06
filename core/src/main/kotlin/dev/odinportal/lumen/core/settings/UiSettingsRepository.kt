package dev.odinportal.lumen.core.settings

import kotlinx.coroutines.flow.Flow

enum class UiSize(val scale: Float) { COMPACT(1.0f), DEFAULT(1.25f), LARGE(1.5f) }

enum class TextSize(val multiplier: Float) { P100(1.0f), P115(1.15f), P130(1.3f), P150(1.5f) }

data class UiSettings(
    val uiSize: UiSize = UiSize.DEFAULT,
    val textSize: TextSize = TextSize.P115,
    val reducedMotion: Boolean = false,
    val oledBlack: Boolean = false,
    /** Stronger text, opaque shades behind text over art and a thicker focus ring, through the theme's tokens. */
    val highContrast: Boolean = false,
    /** The battery's percentage inside its icon in the top bar (user, 2026-12-05). */
    val batteryPercent: Boolean = true,
    /** The top bar's clock: 24-hour (true), 12-hour (false), or as Android's own setting has it (null) (user, 2026-12-05). */
    val clock24Hour: Boolean? = null,
    /** One of Selene's palettes by id (`theme/Palettes`); unknown ids fall back to Selene's own. */
    val themeId: String = "selene",
    /**
     * Selene's background choice (`Profile.Wallpaper`): a bundled wallpaper as `<theme>/<file>`, one of the user's own as
     * its `content://` document URI, or null for the theme's own.
     */
    val wallpaper: String? = null,
    /** What Spotlight and Collection show behind the games (Selene's "Show"): the focused game's art, or the background only. */
    val homeBackground: HomeBackground = HomeBackground.GAME_ART,
    /** Selene's "Shuffle my wallpapers": when the background is one of the user's own, a different one of them each start. */
    val shuffleWallpapers: Boolean = false,
    /** Selene's "Start-up sound" (`startsound`): the chime as Lumen starts. */
    val startUpSound: Boolean = true,
    val spotlight: SpotlightSettings = SpotlightSettings(),
    val library: LibrarySettings = LibrarySettings(),
    val notifications: NotificationSettings = NotificationSettings(),
)

/** Selene's Trailer delay (`trailerdelay`): how long a game stays selected before its trailer plays; [NEVER]: only when opened. */
enum class TrailerDelay(val millis: Long?) { S1(1_000L), S2_5(2_500L), S5(5_000L), NEVER(null) }

/** Selene's Idle screen (`idle`): game art after this long without input, or never. */
enum class IdleScreenAfter(val millis: Long?) { NEVER(null), MIN_5(5 * 60_000L), MIN_10(10 * 60_000L), MIN_20(20 * 60_000L) }

/** Selene's Spotlight group (`Features`, Group "Spotlight"): which cards lead the row, its shade and timers. */
data class SpotlightSettings(
    val capturesCard: Boolean = true,
    val activityCard: Boolean = true,
    val surpriseCard: Boolean = true,
    val newsCard: Boolean = true,
    val storeCard: Boolean = true,
    /** Selene's "Pictures under cards": a focused card's pictures (captures, recent games, headlines...) under it. */
    val cardPictures: Boolean = true,
    val trailerDelay: TrailerDelay = TrailerDelay.S2_5,
    val idleScreen: IdleScreenAfter = IdleScreenAfter.NEVER,
    /** Selene's "Background shade" (`shade`): how much of the art's shade behind the text is drawn, 0 to 100 %. */
    val backgroundShade: Int = 100,
)

/** Settings > Library: what the Collection view shows around its row of covers. */
data class LibrarySettings(
    /** The focused cover's trailer in the box at the top right. */
    val trailers: Boolean = true,
    /** The game's genres under its figures. */
    val genres: Boolean = true,
    /** The game's RetroAchievements progress at the right. */
    val achievements: Boolean = true,
)

/** How long notices and the session card stay: a share of their usual time. */
enum class NoticeTime(val factor: Float) {
    SHORT(0.5f),
    NORMAL(1f),
    LONG(2f),
    ;

    /** [millis] (the usual time) at this length. */
    fun of(millis: Long): Long = (millis * factor).toLong()
}

/** Selene's Notifications group (`sessioncard`, `taskcards`, `updatecheck`) and its "Notification sound" (`notifysound`). */
data class NotificationSettings(
    val sessionCard: Boolean = true,
    /** The cards for game media and GameNative downloads. */
    val progressCards: Boolean = true,
    val sound: Boolean = true,
    val time: NoticeTime = NoticeTime.NORMAL,
    /** The daily check for a new Lumen and its notice. */
    val updateChecks: Boolean = true,
)

enum class HomeBackground { GAME_ART, BACKGROUND_ONLY }

/** Whether the user allowed game media downloads (Selene's DownloadConsent): asked once, Not now keeps them off. */
enum class MediaConsent { UNASKED, NOT_NOW, ALLOWED }

/** The trailer cache's cap. [OFF] streams trailers without keeping anything on disk. */
enum class TrailerCacheSize(val bytes: Long) {
    OFF(0L),
    MB_150(150L * 1024 * 1024),
    MB_300(300L * 1024 * 1024),
    GB_1(1024L * 1024 * 1024),
}

/**
 * What Lumen may download for the library. Downloads run while [consent] is [MediaConsent.ALLOWED], which a fresh
 * install starts with (no stored choice); a stored choice (Not now, Stop downloads, or an older install's unanswered
 * question) is kept. [gameArt] covers covers, backgrounds, logos and screenshots, and [trailers] covers trailer lookups
 * and playback.
 */
data class MediaDownloads(
    val consent: MediaConsent = MediaConsent.ALLOWED,
    val gameArt: Boolean = true,
    val trailers: Boolean = true,
    val trailerCache: TrailerCacheSize = TrailerCacheSize.MB_300,
) {
    val allowed: Boolean get() = consent == MediaConsent.ALLOWED
    val artAllowed: Boolean get() = allowed && gameArt
    val trailersAllowed: Boolean get() = allowed && trailers
}

interface UiSettingsRepository {
    val settings: Flow<UiSettings>
    suspend fun update(transform: (UiSettings) -> UiSettings)
}
