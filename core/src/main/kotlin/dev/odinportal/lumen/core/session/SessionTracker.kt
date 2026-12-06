package dev.odinportal.lumen.core.session

import dev.odinportal.lumen.core.library.GameEntry

/**
 * The play sessions of the games Lumen starts. A session runs from a launch until the game ends (it is closed, gone, or
 * another game is launched), across any number of trips back to Lumen: going back to the game (Resume, the double-Home
 * pause ending) continues it. Only the time the game is in front counts, so time paused behind Lumen doesn't.
 */
interface SessionTracker {
    /** A launch from Lumen: a new session, closing any other open one. */
    suspend fun onGameLaunched(game: GameEntry, atMillis: Long)

    /** The game is back in front without a new launch (Resume): its open session goes on, or one opens if none is. */
    suspend fun onGameResumed(game: GameEntry, atMillis: Long) = Unit

    /** The game's own window came to the front some other way (recents): its open session counts time again. */
    suspend fun onGameInFront(packageName: String, atMillis: Long) = Unit

    /** No game is in front any more (Lumen or another app is): the open sessions stop counting time. */
    suspend fun onGameHidden(atMillis: Long) = Unit

    /**
     * Lumen is in front again: the open sessions stop counting time, and every one but [runningGameId]'s (the game still
     * running behind Lumen) ends. Returns the ended ones with how long each was played (Selene's session card).
     */
    suspend fun onLumenResumed(atMillis: Long, runningGameId: String?): List<EndedSession> = emptyList()

    /** [gameId] ended (closed, or found gone): its open session closes. */
    suspend fun onGameEnded(gameId: String, atMillis: Long): EndedSession? = null

    /**
     * [gameId]'s launch at [launchedAtMillis] closed before the game started: the sessions it opened from then on are
     * dropped, so the failed try counts as neither play time nor last played.
     */
    suspend fun onLaunchFailed(gameId: String, launchedAtMillis: Long) = Unit

    /** The newest open session: after Lumen was killed and started again, the game it shows may still be running. */
    suspend fun openSession(): OpenSession? = null
}

/** A play session Lumen just closed: [playedMillis] is the time the game was in front. */
data class EndedSession(val gameId: String, val playedMillis: Long)

/** A session still open: the game Lumen started at [startedAt] ([source] is its `GameSource` name). */
data class OpenSession(val gameId: String, val packageName: String, val source: String, val startedAt: Long)
