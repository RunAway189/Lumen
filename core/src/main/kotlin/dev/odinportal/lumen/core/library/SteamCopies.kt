package dev.odinportal.lumen.core.library

/**
 * One owned Steam game can be in the library twice, as GameNative's copy and DroidDeck's ("gamenative:STEAM:620" and
 * "droiddeck:STEAM:620"). Both stand for the same game: this is the key they share, or null for any other game.
 */
fun steamCopyKey(gameId: String): String? {
    val parts = gameId.split(':')
    if (parts.size != 3 || parts[1] != "STEAM") return null
    if (parts[0] != "gamenative" && parts[0] != "droiddeck") return null
    return parts[2].toIntOrNull()?.let { "steam:$it" }
}

/**
 * Every copy of a Steam game with the history of the game: played last when either copy was, and the time played in
 * both. Lumen records a session against the copy that was launched and closes any other open session first, so the
 * copies' sessions never overlap and their times add up without counting anything twice. Other games are untouched.
 */
fun withSharedSteamHistory(games: List<GameEntry>): List<GameEntry> {
    val groups = games.filter { steamCopyKey(it.id) != null }.groupBy { steamCopyKey(it.id)!! }.filterValues { it.size > 1 }
    if (groups.isEmpty()) return games
    val history = groups.mapValues { (_, copies) ->
        copies.mapNotNull { it.lastPlayedAtMillis }.maxOrNull() to copies.sumOf { it.totalPlayMillis }
    }
    return games.map { game ->
        val (last, total) = steamCopyKey(game.id)?.let { history[it] } ?: return@map game
        game.copy(lastPlayedAtMillis = last, totalPlayMillis = total)
    }
}
