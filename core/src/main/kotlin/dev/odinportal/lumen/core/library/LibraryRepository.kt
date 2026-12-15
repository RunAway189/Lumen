package dev.odinportal.lumen.core.library

import android.content.ComponentName
import kotlinx.coroutines.flow.StateFlow

enum class GameSource { ANDROID_NATIVE, GAMENATIVE, MOONLIGHT, DROIDDECK, EMULATION }

/**
 * Whether the provider has the game ready to play. Owned Steam games are [NOT_INSTALLED] when GameNative's Frontend Sync
 * folder has no file for them, and [UNKNOWN] when no folder is set.
 */
enum class InstallState { INSTALLED, NOT_INSTALLED, UNKNOWN }

data class GameArtwork(
    val iconUri: String? = null,
    val coverUri: String? = null,
    val heroUri: String? = null,
    val logoUri: String? = null,
)

/** When one copy of a game was last played and for how long, without the game's other copies ([withSharedSteamHistory]). */
data class CopyHistory(val lastPlayedAtMillis: Long?, val totalPlayMillis: Long)

data class GameEntry(
    val id: String,
    val title: String,
    val packageName: String,
    val component: ComponentName?,
    val source: GameSource,
    val lastPlayedAtMillis: Long?,
    val totalPlayMillis: Long,
    val artwork: GameArtwork = GameArtwork(),
    val launchExtras: Map<String, String> = emptyMap(),
    val isFavourite: Boolean = false,
    val isHidden: Boolean = false,
    val installState: InstallState = InstallState.INSTALLED,
    /** Added by hand (a Moonlight app from a pin request), not found by a source. */
    val isManual: Boolean = false,
    /** When Lumen first saw it (0: before Lumen kept this). */
    val addedAtMillis: Long = 0L,
    /** Taken out of the library (Remove from library): in no list until put back. */
    val isRemoved: Boolean = false,
    /** A game from a PC streaming host that doesn't answer now ("PC offline"): A says so instead of opening Moonlight. */
    val hostOffline: Boolean = false,
    /** This copy's own history when the figures above count the game's other copies too; null: they are its own. */
    val ownHistory: CopyHistory? = null,
) {
    /** The game with only what was played from this copy: what its source's own tab goes by. */
    fun withOwnHistory(): GameEntry = ownHistory?.let {
        copy(lastPlayedAtMillis = it.lastPlayedAtMillis, totalPlayMillis = it.totalPlayMillis, ownHistory = null)
    } ?: this
}

interface LibraryRepository {
    val games: StateFlow<List<GameEntry>>
    suspend fun refresh()
    fun game(id: String): GameEntry? = games.value.firstOrNull { it.id == id }
}
