package dev.odinportal.lumen.core.library

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** One `<game>` of an ES-DE `gamelist.xml`: its ROM [path] (`./x.chd`) and the flags Lumen imports. */
data class EsDeGame(val path: String, val name: String?, val favorite: Boolean, val hidden: Boolean)

/**
 * ES-DE's `gamelists/<system>/gamelist.xml`, read leniently: a stray `&` or a missing tag only loses that value, never the
 * file. Play counts and last-played times are left out on purpose (Lumen never writes play history it didn't see).
 */
object EsDeGamelist {
    private val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val GAME = Regex("<game\\b[^>]*?(?<!/)>(.*?)</game\\s*>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val ENCODING = Regex("encoding\\s*=\\s*[\"']([A-Za-z0-9._:-]+)[\"']")
    private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);")

    fun parse(bytes: ByteArray): List<EsDeGame> = parse(decode(bytes))

    fun parse(text: String): List<EsDeGame> = GAME.findAll(COMMENT.replace(text, "")).mapNotNull { match ->
        val body = match.groupValues[1]
        val path = field(body, "path")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        EsDeGame(
            path = path,
            name = field(body, "name")?.takeIf { it.isNotEmpty() },
            favorite = flag(field(body, "favorite")),
            hidden = flag(field(body, "hidden")),
        )
    }.toList()

    /** The file's text: a byte-order mark or the XML declaration's encoding, else UTF-8, else Windows-1252. */
    fun decode(bytes: ByteArray): String {
        fun b(i: Int) = bytes.getOrNull(i)?.toInt()?.and(0xFF)
        when {
            b(0) == 0xEF && b(1) == 0xBB && b(2) == 0xBF -> return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            b(0) == 0xFF && b(1) == 0xFE -> return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            b(0) == 0xFE && b(1) == 0xFF -> return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        val head = String(bytes, 0, minOf(bytes.size, 200), Charsets.ISO_8859_1)
        val declared = head.takeIf { it.trimStart().startsWith("<?xml") }?.let { ENCODING.find(it)?.groupValues?.get(1) }
        val charset = declared?.let { runCatching { Charset.forName(it) }.getOrNull() }
        if (charset != null && charset != Charsets.UTF_8) return String(bytes, charset)
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (e: CharacterCodingException) {
            String(bytes, runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1))
        }
    }

    private fun field(body: String, tag: String): String? {
        val match = Regex("<$tag\\b[^>]*?(?<!/)>(.*?)</$tag\\s*>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(body)
            ?: return null
        val raw = match.groupValues[1].trim()
        val text = if (raw.startsWith("<![CDATA[") && raw.endsWith("]]>")) raw.substring(9, raw.length - 3) else unescape(raw)
        return text.trim()
    }

    private fun flag(value: String?): Boolean = value?.lowercase() in setOf("true", "1", "yes")

    private fun unescape(text: String): String = ENTITY.replace(text) { m ->
        when (val e = m.groupValues[1]) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            else -> {
                val code = if (e.startsWith("#x")) e.substring(2).toIntOrNull(16) else e.substring(1).toIntOrNull()
                code?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: m.value
            }
        }
    }
}

/** A ROM in Lumen's library as the ES-DE import sees it. */
data class EsDeRom(val id: String, val systemId: String, val documentId: String, val favourite: Boolean, val hidden: Boolean)

/** What an import changes: the games to make favourites and to hide (only ones not already so), and how many matched. */
data class EsDeImportPlan(val favourites: List<String>, val hidden: List<String>, val matched: Int)

/** The outcome of an import: how many game lists were read, games matched, and favourites and hidden games added. */
data class EsDeImportResult(val gamelists: Int, val matched: Int, val favourites: Int, val hidden: Int)

object EsDeMatcher {
    /**
     * Matches each list (by its ES-DE system folder name) to Lumen's [roms] of the same system by ROM file name; when two
     * ROMs share a name (in different subfolders) the list's path decides. Flags only ever get added, never taken away.
     */
    fun plan(lists: Map<String, List<EsDeGame>>, roms: List<EsDeRom>): EsDeImportPlan {
        val bySystem = roms.groupBy { it.systemId }.mapValues { (_, list) -> list.groupBy { fileName(it.documentId).lowercase() } }
        val matched = linkedSetOf<String>()
        val favourites = linkedSetOf<String>()
        val hidden = linkedSetOf<String>()
        for ((folder, games) in lists) {
            val system = Emulation.systemForFolder(folder) ?: continue
            val byName = bySystem[system.id] ?: continue
            for (game in games) {
                val path = game.path.replace('\\', '/').removePrefix("./").trim()
                val candidates = byName[fileName(path).lowercase()] ?: continue
                val chosen = if (candidates.size > 1) {
                    candidates.filter { it.documentId.substringAfter(':').lowercase().endsWith("/" + path.lowercase()) }.ifEmpty { candidates }
                } else {
                    candidates
                }
                for (rom in chosen) {
                    matched += rom.id
                    if (game.favorite && !rom.favourite) favourites += rom.id
                    if (game.hidden && !rom.hidden) hidden += rom.id
                }
            }
        }
        return EsDeImportPlan(favourites.toList(), hidden.toList(), matched.size)
    }

    private fun fileName(path: String): String = path.substringAfterLast('/')
}
