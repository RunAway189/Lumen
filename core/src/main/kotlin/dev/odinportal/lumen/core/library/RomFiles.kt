package dev.odinportal.lumen.core.library

/** The files of one ROM on this device and their size together: a disc image is a small sheet (`.cue`) and its tracks. */
data class RomFiles(val count: Int, val bytes: Long) {
    companion object {
        private val CUE = Regex("""^\s*FILE\s+(?:"([^"]+)"|(\S+))""", RegexOption.IGNORE_CASE)
        private val GDI = Regex("""^\s*\d+\s+\d+\s+\d+\s+\d+\s+(?:"([^"]+)"|(\S+))""")

        /** Whether the file [name] only names the game's other files, so it has to be read to find them. */
        fun isSheet(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in setOf("cue", "gdi", "m3u")

        /** The other files of the game whose file is [name] ([text]: a sheet's content). Only files beside it: never another folder's. */
        fun beside(name: String, text: String): List<String> {
            fun names(line: Regex) = text.lines().mapNotNull { row -> line.find(row)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } } }
            val found = when (name.substringAfterLast('.', "").lowercase()) {
                "cue" -> names(CUE)
                "gdi" -> names(GDI)
                "m3u" -> text.lines().map { it.trim().trimStart('\uFEFF') }.filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.substringBefore('|') }
                "ccd" -> name.dropLast(3).let { listOf(it + "img", it + "sub") }
                else -> emptyList()
            }
            return found.map { it.trim().removePrefix("./") }
                .filter { it.isNotEmpty() && '/' !in it && '\\' !in it && ':' !in it && it != ".." && it != name }
                .distinct()
        }
    }
}
