package dev.odinportal.lumen.core.library

/**
 * GameNative "Frontend Sync" export format (GameNative `FrontendSyncManager`): one file per installed
 * game named `<sanitized title><ext>` whose UTF-8 content is the numeric app id. GameNative replaces
 * `\/:*?"<>|` in titles with `_`, so titles cannot be restored exactly.
 */
object GameNativeSyncParser {
    private val SOURCES_BY_EXTENSION = mapOf(
        "steam" to "STEAM",
        "epic" to "EPIC",
        "gog" to "GOG",
        "amazon" to "AMAZON",
        "pcgame" to "CUSTOM_GAME",
        "ea" to "EA",
        "ubisoft" to "UBISOFT",
    )
    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")
    const val MAX_FILE_BYTES = 64

    data class Entry(val title: String, val gameSource: String, val appId: Int)

    fun gameSourceFor(fileName: String): String? = SOURCES_BY_EXTENSION[extension(fileName)]

    fun isImage(fileName: String): Boolean = extension(fileName) in IMAGE_EXTENSIONS

    fun baseName(fileName: String): String = fileName.substringBeforeLast('.', fileName)

    /** Returns null for files that are not sync files or whose id cannot be launched (0 = unmapped GOG id). */
    fun parse(fileName: String, content: String): Entry? {
        val gameSource = gameSourceFor(fileName) ?: return null
        val title = baseName(fileName).trim()
        if (title.isEmpty()) return null
        val appId = content.removePrefix("\uFEFF").trim().toIntOrNull() ?: return null
        if (appId == 0) return null
        return Entry(title = title, gameSource = gameSource, appId = appId)
    }

    /**
     * GameNative writes its CUSTOM_GAME export from the Steam table, so an installed Steam game can also
     * appear as `.pcgame`. Keep the `.steam` entry when both name the same id.
     */
    fun dedupe(entries: List<Entry>): List<Entry> {
        val steamIds = entries.filter { it.gameSource == "STEAM" }.map { it.appId }.toSet()
        return entries
            .filterNot { it.gameSource == "CUSTOM_GAME" && it.appId in steamIds }
            .distinctBy { it.gameSource to it.appId }
    }

    /**
     * The name to show for a file title. GameNative turns `:` into `_`, and a colon followed by a space
     * ("Ori and the Blind Forest_ Definitive Edition") is by far the usual case, so that one is put back.
     */
    fun displayTitle(title: String): String = title.replace("_ ", ": ")

    private fun extension(fileName: String): String =
        if ('.' in fileName) fileName.substringAfterLast('.').lowercase() else ""
}
