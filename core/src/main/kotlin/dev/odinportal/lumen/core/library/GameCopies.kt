package dev.odinportal.lumen.core.library

import dev.odinportal.lumen.core.metadata.TitleMatcher

/**
 * One game in more than one place (ELDEN RING in GameNative, DroidDeck and as a Moonlight stream): the copies stand for the
 * same game. Steam copies are the same by Steam app id ([steamCopyKey]); GameNative, DroidDeck and Moonlight games also by
 * their title (case, marks and punctuation ignored), as are a PC runner's shortcuts ([PcRunners]: ELDEN RING pinned from
 * Winlator). A Switch game here both as a dump and compiled is one game by its title ID, a copy per app that plays it (Eden,
 * Peanuts Native). Android apps and ROMs are never merged by name, and two games of one source (two PCs' streams) stay two.
 */
object GameCopies {
    private val PC_SOURCES = setOf(GameSource.GAMENATIVE, GameSource.DROIDDECK, GameSource.MOONLIGHT)

    /** The keys [game] can be matched by: its Steam app, its title when it comes from a PC source, a Switch game's title ID. */
    private fun keys(game: GameEntry): List<String> = buildList {
        steamCopyKey(game.id)?.let(::add)
        if (game.source in PC_SOURCES || PcRunners.runnerOf(game) != null) {
            val compact = TitleMatcher.compact(TitleMatcher.plainer(game.title))
            if (compact.length >= MIN_TITLE) add("title:$compact")
        }
        if (Emulation.switchPlayer(game) != null) Emulation.switchGameKey(game.launchExtras)?.let(::add)
    }

    /**
     * Where [game] plays from: its source, or for a runner's shortcut the runner, so Winlator's and GameHub's join one game;
     * for a Switch game its emulator.
     */
    private fun place(game: GameEntry): String = PcRunners.runnerOf(game) ?: Emulation.switchPlayer(game) ?: game.source.name

    /**
     * [games] grouped into the games they stand for, in the order of each group's first game. A group has at most one
     * entry of each source (each runner), so one source's two entries of a title are never merged; those stay groups of their own.
     */
    fun groups(games: List<GameEntry>): List<List<GameEntry>> {
        val byKey = HashMap<String, MutableList<GameEntry>>()
        val order = ArrayList<MutableList<GameEntry>>()
        for (game in games) {
            val keys = keys(game)
            val found = keys.firstNotNullOfOrNull { key ->
                byKey[key]?.takeIf { group -> group.none { place(it) == place(game) } }
            }
            val group = found ?: mutableListOf<GameEntry>().also { order.add(it) }
            group.add(game)
            keys.forEach { byKey.getOrPut(it) { group } }
        }
        return order
    }

    /**
     * [game] and its other copies in [library], the one to play first at the front ([rank]). Just [game] when it has no
     * other copy.
     */
    fun copiesOf(game: GameEntry, library: List<GameEntry>): List<GameEntry> {
        val all = if (library.any { it.id == game.id }) library else library + game
        val group = groups(all).first { members -> members.any { it.id == game.id } }
        return group.sortedWith(order)
    }

    /** The apps a Switch game here in more than one version plays in, by the id of each version, the one to play first at the front. */
    fun switchPlayers(library: List<GameEntry>): Map<String, List<String>> = buildMap {
        for (group in groups(library.filter { Emulation.switchPlayer(it) != null })) {
            if (group.size < 2) continue
            val players = group.sortedWith(order).mapNotNull(Emulation::switchPlayer)
            group.forEach { put(it.id, players) }
        }
    }

    /** The copies of one game, the one to play first at the front: by [rank], then source, then compiled before its dump. */
    val order: Comparator<GameEntry> = compareBy<GameEntry>(::rank).thenBy { it.source.ordinal }.thenBy { !Emulation.isCompiledSwitchGame(it.launchExtras) }

    /** Lower plays first: installed on the device, a stream of a PC that is on, GameNative's, unknown, the rest. */
    fun rank(game: GameEntry): Int = when {
        game.installState == InstallState.INSTALLED && game.source != GameSource.MOONLIGHT -> 0
        game.source == GameSource.MOONLIGHT && !game.hostOffline && game.installState != InstallState.NOT_INSTALLED -> 1
        game.source == GameSource.GAMENATIVE -> 2
        game.installState == InstallState.UNKNOWN -> 3
        else -> 4
    }

    private const val MIN_TITLE = 3
}
