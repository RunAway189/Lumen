package dev.odinportal.lumen.core.metadata

import java.text.Normalizer
import java.util.Locale

/**
 * Picks the store entry a local title is, after Selene's `GameTitleMatch`: an exact normalized name first, then the
 * same name without an edition suffix, then a near-identical spelling. A sequel, subtitle, demo or DLC never counts as
 * the base game just because its name starts the same, and any ambiguity is no match.
 */
object TitleMatcher {
    data class Candidate(val id: String, val name: String)

    const val SIMILARITY_THRESHOLD = 0.92

    private val PUNCTUATION_OR_SPACE = Regex("""[\p{P}\p{S}\s]+""")
    private val COMBINING_MARKS = Regex("""\p{Mn}+""")
    private val EDITION_SUFFIX = Regex(
        """\s+(?:(?:ultimate|game of the year|goty|complete|definitive|deluxe|standard|collector s|collectors|enhanced|digital deluxe) edition)$""",
    )
    private val TRADEMARKS = Regex("""[™®©]""")
    private val BRACKETS = Regex("""\s*(?:\[[^\]]*]|\((?!(?:19|20)\d\d\))[^)]*\))""")
    private val STORE_SUFFIX = Regex("""\s+(?:-\s+)?(?:GOG|Epic Games|Windows 10|Win10|PC|Switch|NSW)(?: Edition| Version)?$""", RegexOption.IGNORE_CASE)
    private val NUMBER_TOKEN = Regex("""^(?:\d+|[ivx]+)$""")
    private val NON_GAME_WORDS = setOf("demo", "soundtrack", "ost", "dlc", "artbook", "season pass", "playtest", "beta", "trial")

    fun normalize(name: String?): String {
        val unmarked = name.orEmpty().replace(TRADEMARKS, "")
        val decomposed = Normalizer.normalize(unmarked, Normalizer.Form.NFKD).replace(COMBINING_MARKS, "")
        return decomposed.lowercase(Locale.ROOT).replace(PUNCTUATION_OR_SPACE, " ").trim()
    }

    /** The name without trademark marks, [tags], (notes) except a year, and a store suffix: "Hades [GOG]" is "Hades". */
    fun plainer(name: String): String {
        var s = name.replace(TRADEMARKS, "")
        s = s.replace(BRACKETS, " ")
        s = s.replace(STORE_SUFFIX, "")
        return s.replace(Regex("""\s+"""), " ").trim()
    }

    /**
     * Selene's `Norm`: lower case with everything but a-z and 0-9 removed, so punctuation, spaces and marks never matter
     * ("Honkai Star Rail" is "Honkai: Star Rail"). IGDB, SteamGridDB and YouTube matches compare names this way.
     */
    fun compact(name: String?): String = name.orEmpty().lowercase(Locale.ROOT).filter { it in 'a'..'z' || it in '0'..'9' }

    fun baseTitle(normalized: String): String = normalized.replace(EDITION_SUFFIX, "")

    fun select(name: String, candidates: List<Candidate>): String? {
        val want = normalize(name)
        if (want.isEmpty()) return null
        val list = candidates.filter { it.id.isNotEmpty() && it.name.isNotBlank() }

        val exact = list.filter { normalize(it.name) == want }.map { it.id }.distinct()
        if (exact.isNotEmpty()) return exact.singleOrNull()

        val wantBase = baseTitle(want)
        val editions = list.filter { baseTitle(normalize(it.name)) == wantBase }.map { it.id }.distinct()
        if (editions.isNotEmpty()) return editions.singleOrNull()

        val near = list
            .filter { isComparable(want, normalize(it.name)) }
            .map { it.id to similarity(wantBase, baseTitle(normalize(it.name))) }
            .filter { it.second >= SIMILARITY_THRESHOLD }
        val best = near.maxOfOrNull { it.second } ?: return null
        return near.filter { it.second == best }.map { it.first }.distinct().singleOrNull()
    }

    /** 1 - Levenshtein distance / longer length, over normalized names. */
    fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val longer = maxOf(a.length, b.length)
        if (longer == 0) return 1.0
        return 1.0 - levenshtein(a, b).toDouble() / longer
    }

    private fun isComparable(want: String, candidate: String): Boolean {
        if (numberTokens(want) != numberTokens(candidate)) return false
        val wantWords = " $want "
        return NON_GAME_WORDS.none { word -> " $word " in " $candidate " && " $word " !in wantWords }
    }

    private fun numberTokens(normalized: String): List<String> =
        normalized.split(' ').filter { NUMBER_TOKEN.matches(it) }

    private fun levenshtein(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }
}
