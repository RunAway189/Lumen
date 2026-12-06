package dev.odinportal.lumen.core.db

import androidx.room.ColumnInfo
import androidx.room.DatabaseView
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "games", indices = [Index("source")])
data class GameEntity(
    @PrimaryKey val id: String,
    val source: String,
    val title: String,
    val packageName: String,
    val componentClass: String?,
    val iconUri: String?,
    val coverUri: String?,
    val heroUri: String?,
    val logoUri: String?,
    val launchExtras: Map<String, String>,
    @ColumnInfo(defaultValue = "1") val installed: Boolean = true,
    @ColumnInfo(defaultValue = "0") val manual: Boolean = false,
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
    @ColumnInfo(defaultValue = "0") val favourite: Boolean = false,
    @ColumnInfo(defaultValue = "NULL") val customTitle: String? = null,
    @ColumnInfo(defaultValue = "INSTALLED") val installState: String = "INSTALLED",
    val updatedAt: Long,
    /**
     * When Lumen first saw the game (the Collection's Recently added). Games from before version 8 have 0; a row a source
     * inserts without it gets its [updatedAt] right after ([GameDao.stampAdded]).
     */
    @ColumnInfo(defaultValue = "NULL") val addedAt: Long? = null,
    /**
     * Taken out of the library (Game options > Remove from library): left out of every list until restored (Settings >
     * Hidden games) or added again by hand. A rescan never brings it back; its favourite, name and play history stay.
     */
    @ColumnInfo(defaultValue = "0") val removed: Boolean = false,
)

/** Discovery-owned columns of [GameEntity]; upserting it never touches the user overrides. */
data class DiscoveredGameRow(
    val id: String,
    val source: String,
    val title: String,
    val packageName: String,
    val componentClass: String?,
    val iconUri: String?,
    val coverUri: String?,
    val heroUri: String?,
    val logoUri: String?,
    val launchExtras: Map<String, String>,
    val installed: Boolean,
    val manual: Boolean,
    val installState: String,
    val updatedAt: Long,
)

@Entity(tableName = "sessions", indices = [Index("gameId"), Index("endedAt")])
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val gameId: String,
    val packageName: String,
    val startedAt: Long,
    /** Null while the session is open. A closed session ends at `startedAt` plus the time the game was in front. */
    val endedAt: Long?,
    val source: String,
    val endReason: String?,
    /** While open: the time the game was in front before [segmentStartedAt]. */
    @ColumnInfo(defaultValue = "0") val playedMillis: Long = 0,
    /** While open: when the game last came to the front; null while it isn't in front. */
    val segmentStartedAt: Long? = null,
)

object SessionEndReason {
    const val LUMEN_RESUMED = "LUMEN_RESUMED"
    const val USAGE_STATS = "USAGE_STATS"
    const val SUPERSEDED = "SUPERSEDED"
    const val CAPPED = "CAPPED"
    const val REBOOTED = "REBOOTED"
    const val GAME_ENDED = "GAME_ENDED"
}

@DatabaseView(
    viewName = "play_stats",
    value = """
        SELECT gameId,
               MAX(startedAt) AS lastPlayedAt,
               SUM(CASE WHEN endedAt IS NULL THEN playedMillis WHEN endedAt > startedAt THEN endedAt - startedAt ELSE 0 END)
                   AS totalPlayMillis,
               COUNT(*) AS sessionCount
        FROM sessions
        GROUP BY gameId
    """,
)
data class PlayStats(
    val gameId: String,
    val lastPlayedAt: Long,
    val totalPlayMillis: Long,
    val sessionCount: Int,
)

data class GameWithStats(
    @Embedded val game: GameEntity,
    val lastPlayedAt: Long?,
    val totalPlayMillis: Long,
)
