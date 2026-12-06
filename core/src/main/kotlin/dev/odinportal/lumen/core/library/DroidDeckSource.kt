package dev.odinportal.lumen.core.library

import android.content.Context
import android.net.Uri
import dev.odinportal.lumen.core.steam.OwnedSteamGame

/**
 * DroidDeck "Frontend files" export (DroidDeck `GameFiles`, docs/frontend-integration.md): one file per installed game
 * named `<title>.<ext>` (or `<title> (<id>).<ext>` when two titles collide) holding only its DroidDeck id, an unsigned
 * 64-bit number. Steam and added games use `.steam`; store games use the store's own extension.
 */
object DroidDeckFrontendFiles {
    private val SOURCES_BY_EXTENSION = mapOf(
        "steam" to "STEAM",
        "droiddeck" to "STEAM",
        "epic" to "EPIC",
        "gog" to "GOG",
        "amazon" to "AMAZON",
        "xbox" to "XBOX",
        "ubisoft" to "UBISOFT",
        "ea" to "EA",
        "rockstar" to "ROCKSTAR",
        "battlenet" to "BATTLENET",
        "itch" to "ITCH",
        "gamejolt" to "GAMEJOLT",
        "pcgame" to "CUSTOM_GAME",
    )
    private val ID = Regex("^[0-9]{1,20}$")
    const val MAX_FILE_BYTES = 64

    data class Entry(val title: String, val gameSource: String, val appId: String)

    fun gameSourceFor(fileName: String): String? =
        if (fileName.startsWith('.')) null else SOURCES_BY_EXTENSION[fileName.substringAfterLast('.', "").lowercase()]

    fun parse(fileName: String, content: String): Entry? {
        val gameSource = gameSourceFor(fileName) ?: return null
        val appId = content.removePrefix("\uFEFF").trim()
        if (!ID.matches(appId) || appId.toULongOrNull() == null || appId.toULong() == 0UL) return null
        val title = fileName.substringBeforeLast('.').removeSuffix(" ($appId)").trim()
        if (title.isEmpty()) return null
        return Entry(title, gameSource, appId)
    }
}

/**
 * DroidDeck games from the frontend-files folder the user picked with `ACTION_OPEN_DOCUMENT_TREE`, merged like
 * GameNative's with the owned games of the optional Steam account ([ownedSteamGames], null when signed out).
 */
class DroidDeckSource(
    private val context: Context,
    private val treeUriProvider: suspend () -> String?,
    private val ownedSteamGames: suspend () -> List<OwnedSteamGame>? = { null },
) : LibrarySource {
    override val source = GameSource.DROIDDECK
    override val providerPackage: String = Integrations.DROIDDECK_PACKAGE

    override suspend fun discover(): List<DiscoveredGame> {
        val treeUriString = treeUriProvider()
        val owned = ownedSteamGames()
        if (treeUriString == null && owned == null) return emptyList()
        if (!Integrations.isInstalled(context.packageManager, providerPackage)) return emptyList()
        if (treeUriString == null) return merge(null, owned)
        val tree = SafTree(context, Uri.parse(treeUriString))
        check(tree.hasReadGrant()) { "Lumen lost access to the DroidDeck frontend files folder. Pick the folder again." }

        val entries = tree.children(tree.rootId, LABEL)
            .filter { !it.isDirectory && DroidDeckFrontendFiles.gameSourceFor(it.name) != null }
            .mapNotNull { doc -> DroidDeckFrontendFiles.parse(doc.name, tree.readSmallText(doc.id, DroidDeckFrontendFiles.MAX_FILE_BYTES)) }
        return merge(entries, owned)
    }

    companion object {
        private const val LABEL = "DroidDeck frontend files"
        private const val STEAM = "STEAM"

        /**
         * Every exported file is an installed game. Each owned Steam game without a Steam file of its appid is added as
         * [InstallState.NOT_INSTALLED], or [InstallState.UNKNOWN] when there is no folder ([entries] null). An installed
         * Steam game keeps Steam's exact name.
         */
        fun merge(entries: List<DroidDeckFrontendFiles.Entry>?, owned: List<OwnedSteamGame>?): List<DiscoveredGame> {
            val ownedById = owned.orEmpty().associateBy { it.appId.toString() }
            val exported = entries.orEmpty().distinctBy { it.gameSource to it.appId }
            val installedSteamIds = exported.filter { it.gameSource == STEAM }.map { it.appId }.toSet()
            val installed = exported.map { entry ->
                val steamName = if (entry.gameSource == STEAM) ownedById[entry.appId]?.name else null
                discovered(entry.gameSource, entry.appId, steamName ?: entry.title, InstallState.INSTALLED)
            }
            val missingState = if (entries == null) InstallState.UNKNOWN else InstallState.NOT_INSTALLED
            val notInstalled = owned.orEmpty()
                .filter { it.appId.toString() !in installedSteamIds }
                .map { discovered(STEAM, it.appId.toString(), it.name, missingState) }
            return installed + notInstalled
        }

        private fun discovered(gameSource: String, appId: String, title: String, state: InstallState) = DiscoveredGame(
            id = GameIds.droidDeck(gameSource, appId),
            title = title,
            packageName = Integrations.DROIDDECK_PACKAGE,
            componentClass = Integrations.DROIDDECK_ACTIVITY,
            source = GameSource.DROIDDECK,
            launchExtras = mapOf(
                Integrations.DROIDDECK_EXTRA_APP_ID to appId,
                Integrations.DROIDDECK_EXTRA_GAME_SOURCE to gameSource,
            ),
            installState = state,
        )
    }
}
