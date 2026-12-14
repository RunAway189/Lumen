package dev.odinportal.lumen.core.metadata

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * A ROM's game on the player's RomM server, as RomM's own scan identified it (by hash and name, with ScreenScraper,
 * LaunchBox, Hasheous, IGDB, SteamGridDB...): far surer than Lumen's exact-name search, and no new key for Lumen.
 * Picture addresses are absolute (RomM serves its resources without a sign-in).
 */
data class RomMGameInfo(
    val romId: Int,
    val name: String,
    val igdbId: Long? = null,
    val sgdbId: Long? = null,
    val summary: String? = null,
    val genres: List<String> = emptyList(),
    val developer: String? = null,
    val publisher: String? = null,
    val releaseDate: String? = null,
    val coverUrl: String? = null,
    val screenshotUrls: List<String> = emptyList(),
)

/** The RomM server's games, found by a ROM's system and file name (RomM and the ROMs folder name files alike). */
interface RomMMetadata {
    /** The server's address; null while none is set up. */
    suspend fun address(): String?

    /** The game whose file is [fileName] on [systemId]'s platform; null without a server, or when it has no such file. */
    suspend fun find(systemId: String, fileName: String): RomMGameInfo?

    /** The game RomM knows as [romId]; null when it doesn't any more. */
    suspend fun byId(romId: Int): RomMGameInfo?

    /** The Switch game with the title ID [titleId], whatever its file is called; null when the server has none. */
    suspend fun bySwitchTitle(titleId: String): RomMGameInfo? = null

    /** Whether [url] is one of the server's pictures, fetched with [fetch] rather than Lumen's own network rules. */
    fun owns(url: String): Boolean

    /** [url]'s bytes, signed in as the server wants (a server at home may be plain HTTP on the local network). */
    suspend fun fetch(url: String, maxBytes: Int): ByteArray

    companion object {
        /** A release date as Lumen shows IGDB's ("Nov 21, 1993"), from RomM's epoch milliseconds. */
        fun formatDate(epochMillis: Long): String =
            SimpleDateFormat("MMM d, yyyy", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(epochMillis))

        /** [path] (`/assets/romm/resources/...`, or already a full address) on the server at [address]. */
        fun absolute(address: String, path: String): String =
            if (path.startsWith("http://") || path.startsWith("https://")) path else address.trimEnd('/') + "/" + path.trimStart('/')
    }
}
