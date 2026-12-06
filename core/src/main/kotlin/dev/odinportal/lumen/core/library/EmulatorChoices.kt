package dev.odinportal.lumen.core.library

/**
 * The player's emulator choices: a default per system ([systems], system id to package) and an override per game
 * ([games], game id to package). Neither is there by default: the first installed emulator plays it.
 */
data class EmulatorChoices(
    val systems: Map<String, String> = emptyMap(),
    val games: Map<String, String> = emptyMap(),
) {
    /** [packageName] null: back to the first installed. */
    fun withSystem(systemId: String, packageName: String?): EmulatorChoices =
        copy(systems = if (packageName == null) systems - systemId else systems + (systemId to packageName))

    /** [packageName] null: back to the system's default. */
    fun withGame(gameId: String, packageName: String?): EmulatorChoices =
        copy(games = if (packageName == null) games - gameId else games + (gameId to packageName))

    companion object {
        /** A map as preference strings, `key=package` (a package name has no `=`; a key may). */
        fun encode(map: Map<String, String>): Set<String> = map.map { (key, pkg) -> "$key=$pkg" }.toSet()

        fun decode(entries: Set<String>?): Map<String, String> = entries.orEmpty().mapNotNull { entry ->
            val split = entry.lastIndexOf('=')
            if (split <= 0 || split == entry.lastIndex) null else entry.substring(0, split) to entry.substring(split + 1)
        }.toMap()
    }
}
