package dev.odinportal.lumen.core.library

import android.content.Context
import android.net.Uri
import dev.odinportal.lumen.core.steam.OwnedSteamGame

/**
 * GameNative titles from its Frontend Sync export, read through the SAF tree the user granted
 * (`ACTION_OPEN_DOCUMENT_TREE` + persisted read permission), merged with the owned games of the optional Steam account
 * ([ownedSteamGames], null when signed out). GameNative uses one folder per store, so the picked folder and its direct
 * subfolders are scanned. GameNative's private storage is never read.
 */
class GameNativeSource(
    private val context: Context,
    private val treeUriProvider: suspend () -> String?,
    private val ownedSteamGames: suspend () -> List<OwnedSteamGame>? = { null },
) : LibrarySource {
    override val source = GameSource.GAMENATIVE
    override val providerPackage: String = Integrations.GAMENATIVE_PACKAGE

    override suspend fun discover(): List<DiscoveredGame> {
        val location = treeUriProvider()
        val owned = ownedSteamGames()
        if (location == null && owned == null) return emptyList()
        if (!Integrations.isInstalled(context.packageManager, providerPackage)) return emptyList()
        if (location == null) return merge(null, emptyMap(), owned)

        val tree = SafTree(context, Uri.parse(location))
        check(tree.hasReadGrant()) {
            "Lumen lost access to the GameNative folder. Choose it again."
        }
        val entries = mutableListOf<GameNativeSyncParser.Entry>()
        val covers = mutableMapOf<String, String>()
        scan(tree, tree.rootId, depth = 0, entries, covers)
        return merge(entries, covers, owned)
    }

    private fun scan(
        tree: SafTree,
        parentId: String,
        depth: Int,
        entries: MutableList<GameNativeSyncParser.Entry>,
        covers: MutableMap<String, String>,
    ) {
        for (doc in tree.children(parentId, LABEL)) {
            when {
                doc.isDirectory -> if (depth < MAX_DEPTH) scan(tree, doc.id, depth + 1, entries, covers)
                GameNativeSyncParser.isImage(doc.name) -> covers.putIfAbsent(
                    GameNativeSyncParser.baseName(doc.name).trim(),
                    tree.documentUri(doc.id).toString(),
                )
                GameNativeSyncParser.gameSourceFor(doc.name) != null -> {
                    val content = tree.readSmallText(doc.id, GameNativeSyncParser.MAX_FILE_BYTES)
                    GameNativeSyncParser.parse(doc.name, content)?.let(entries::add)
                }
            }
        }
    }

    companion object {
        private const val MAX_DEPTH = 1
        private const val LABEL = "GameNative"
        private const val STEAM = "STEAM"

        /**
         * Every sync file is an installed game. Each owned Steam game without a `.steam` file of its appid is added as
         * [InstallState.NOT_INSTALLED], or [InstallState.UNKNOWN] when there is no sync folder ([syncEntries] null).
         * An installed Steam game keeps Steam's exact name; GameNative's file names replace some characters.
         */
        fun merge(
            syncEntries: List<GameNativeSyncParser.Entry>?,
            covers: Map<String, String>,
            owned: List<OwnedSteamGame>?,
        ): List<DiscoveredGame> {
            val ownedById = owned.orEmpty().associateBy { it.appId }
            val synced = GameNativeSyncParser.dedupe(syncEntries.orEmpty())
            val installedSteamIds = synced.filter { it.gameSource == STEAM }.map { it.appId }.toSet()
            val installed = synced.map { entry ->
                val steamName = if (entry.gameSource == STEAM) ownedById[entry.appId]?.name else null
                discovered(entry.gameSource, entry.appId, steamName ?: GameNativeSyncParser.displayTitle(entry.title), covers[entry.title], InstallState.INSTALLED)
            }
            val missingState = if (syncEntries == null) InstallState.UNKNOWN else InstallState.NOT_INSTALLED
            val notInstalled = owned.orEmpty()
                .filter { it.appId !in installedSteamIds }
                .map { discovered(STEAM, it.appId, it.name, null, missingState) }
            return installed + notInstalled
        }

        private fun discovered(gameSource: String, appId: Int, title: String, coverUri: String?, state: InstallState) =
            DiscoveredGame(
                id = GameIds.gameNative(gameSource, appId),
                title = title,
                packageName = Integrations.GAMENATIVE_PACKAGE,
                componentClass = Integrations.GAMENATIVE_ACTIVITY,
                source = GameSource.GAMENATIVE,
                artwork = GameArtwork(coverUri = coverUri),
                launchExtras = mapOf(
                    Integrations.GAMENATIVE_EXTRA_APP_ID to appId.toString(),
                    Integrations.GAMENATIVE_EXTRA_GAME_SOURCE to gameSource,
                ),
                installState = state,
            )
    }
}
