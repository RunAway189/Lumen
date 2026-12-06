package dev.odinportal.lumen.core.library

/**
 * Lumen's library folder: one folder the user grants once (`Documents/Lumen` by default, or an existing `Lumen` folder),
 * holding a folder per source: `gamenative` (GameNative's Frontend Sync), `droiddeck` (DroidDeck's frontend files) and
 * `roms` (a folder per system, ES-DE's layout). Android lets an app read files other apps wrote only through such a
 * grant (or all-files access, which Lumen doesn't ask for), so this is the one confirmation the library needs.
 */
object LibraryFolders {
    const val GAMENATIVE = "gamenative"
    const val DROIDDECK = "droiddeck"
    const val ROMS = "roms"

    /** The library folder Lumen makes in Documents (apps may create folders there without any permission). */
    const val DEFAULT_PATH = "Documents/Lumen"

    /** A library folder made by hand or by an earlier setup at the top of internal storage; used when it's there. */
    const val TOP_LEVEL_PATH = "Lumen"

    /** ES-DE's default ROMs folder names at the top of a storage volume. */
    val ROM_FOLDER_NAMES = listOf("ROMs", "roms", "Roms")

    data class Folder(val id: String, val name: String)

    /** What a source gets: a folder already in the library folder, the library folder itself, or one to create. */
    sealed interface Target {
        data class Existing(val documentId: String) : Target
        data class Create(val name: String) : Target
        data object Root : Target
    }

    /** Which sources still need a folder. */
    data class Needs(val gameNative: Boolean, val droidDeck: Boolean, val roms: Boolean)

    data class Plan(val gameNative: Target?, val droidDeck: Target?, val roms: Target?)

    /**
     * The folder for each source in [needs], from the library folder's [subfolders]: the one named after the source (any
     * case), else a new one. ROMs: the library folder itself when it already holds system folders (`nes`, `psx`...: the
     * user chose an ES-DE ROMs folder); with no `roms` folder in it and [romsElsewhere] (an ES-DE ROMs folder elsewhere on
     * storage) none, so the ROMs setup can offer that folder instead of an empty new one.
     */
    fun plan(subfolders: List<Folder>, needs: Needs, romsElsewhere: Boolean): Plan {
        fun named(name: String): Folder? = subfolders.firstOrNull { it.name.equals(name, ignoreCase = true) }
        fun target(name: String): Target = named(name)?.let { Target.Existing(it.id) } ?: Target.Create(name)
        val roms = when {
            !needs.roms -> null
            named(ROMS) != null -> target(ROMS)
            subfolders.any { Emulation.systemForFolder(it.name) != null } -> Target.Root
            romsElsewhere -> null
            else -> Target.Create(ROMS)
        }
        return Plan(
            gameNative = if (needs.gameNative) target(GAMENATIVE) else null,
            droidDeck = if (needs.droidDeck) target(DROIDDECK) else null,
            roms = roms,
        )
    }

    /** A folder grant Android holds for Lumen: the tree's URI and its document id (`primary:Lumen/gamenative`). */
    data class Grant(val treeUri: String, val documentId: String)

    /** Grants to take back as the library folder and each source's folder (null: keep what is set, or nothing found). */
    data class Adoption(val library: String?, val gameNative: String?, val droidDeck: String?, val roms: String?) {
        val any: Boolean get() = library != null || gameNative != null || droidDeck != null || roms != null
    }

    /**
     * Folder grants Lumen still holds whose settings were lost (a settings reset, a restore of older data): a grant on
     * `Lumen` or `Documents/Lumen` is the library folder, one ending in `Lumen/gamenative`, `Lumen/droiddeck` or
     * `Lumen/roms` (any case) that source's folder, an ES-DE `ROMs` folder at the top of a volume the ROMs folder. Only
     * what [library] and [needs] say is missing is filled.
     */
    fun adopt(grants: List<Grant>, library: Boolean, needs: Needs): Adoption {
        fun path(grant: Grant) = grant.documentId.substringAfter(':').trim('/').lowercase()
        fun endingIn(folder: String) = grants.firstOrNull { path(it).split('/').takeLast(2) == listOf(TOP_LEVEL_PATH.lowercase(), folder) }?.treeUri
        val libraryPaths = setOf(TOP_LEVEL_PATH.lowercase(), DEFAULT_PATH.lowercase())
        val romFolders = ROM_FOLDER_NAMES.map { it.lowercase() }.toSet()
        return Adoption(
            library = if (library) grants.firstOrNull { path(it) in libraryPaths }?.treeUri else null,
            gameNative = if (needs.gameNative) endingIn(GAMENATIVE) else null,
            droidDeck = if (needs.droidDeck) endingIn(DROIDDECK) else null,
            roms = if (needs.roms) endingIn(ROMS) ?: grants.firstOrNull { path(it) in romFolders }?.treeUri else null,
        )
    }
}

/** What setting up the library folder gave a folder to (sources that already had one keep theirs). */
data class LibraryFolderSetup(val gameNative: Boolean, val droidDeck: Boolean, val roms: Boolean) {
    val any: Boolean get() = gameNative || droidDeck || roms
}
