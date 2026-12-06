package dev.odinportal.lumen.home.shell

import dev.odinportal.lumen.core.library.EsDeImportResult

/** What Settings > Import from ES-DE says when it's done. */
internal data class ImportNotice(val title: String, val body: String, val error: Boolean)

internal fun esDeImportNotice(result: EsDeImportResult): ImportNotice = when {
    result.gamelists == 0 -> ImportNotice("No ES-DE game lists found", "Pick the ES-DE folder.", error = true)
    result.matched == 0 -> ImportNotice("No matching games", "Add the same ROMs folder in Game sources first.", error = true)
    result.favourites == 0 && result.hidden == 0 -> ImportNotice("Nothing new to import", "", error = false)
    else -> ImportNotice(
        "Imported ${count(result.favourites, "favourite", "favourites")} and ${count(result.hidden, "hidden game", "hidden games")}",
        "",
        error = false,
    )
}

private fun count(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"
