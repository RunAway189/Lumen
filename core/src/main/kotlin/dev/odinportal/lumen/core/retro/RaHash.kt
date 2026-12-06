package dev.odinportal.lumen.core.retro

import java.io.InputStream
import java.security.MessageDigest
import java.text.Normalizer

/**
 * How a ROM is identified on RetroAchievements: RA's own hash (rcheevos, docs.retroachievements.org "Game
 * Identification") where it is simple for a cartridge, else the title against the console's game list.
 */
enum class RaHashMethod {
    /** MD5 of the whole file. */
    WHOLE_FILE,

    /** MD5 without the 16-byte iNES (`NES\x1a`) or FDS (`FDS\x1a`) header when the file has one. */
    NES,

    /** MD5 without the 512-byte copier header when the size is 512 over a multiple of 8 KB. */
    SNES,

    /** MD5 of the big-endian (.z64) form: .v64 (16-bit swapped) and .n64 (little-endian) are converted first. */
    N64,

    /** MD5 without the 512-byte header when the size has the 512 bit set (rcheevos `rc_hash_pce`). */
    PC_ENGINE,

    /** MD5 of the file name without its extension (FBNeo's subsystem folders prefixed), not of the contents. */
    ARCADE,

    /** No hash: the title is compared with the console's game list. */
    TITLE,
}

/** Where one of Lumen's systems' games live on RetroAchievements: the RA consoles to look in, and how to match. */
data class RaSystem(val consoleIds: List<Int>, val method: RaHashMethod)

/** Lumen's system ids ([dev.odinportal.lumen.core.library.Emulation]) to RetroAchievements console ids (rcheevos `rc_consoles.h`). */
object RaConsoles {
    const val MEGA_DRIVE = 1
    const val NINTENDO_64 = 2
    const val SUPER_NINTENDO = 3
    const val GAMEBOY = 4
    const val GAMEBOY_ADVANCE = 5
    const val GAMEBOY_COLOR = 6
    const val NINTENDO = 7
    const val PC_ENGINE = 8
    const val SEGA_CD = 9
    const val MASTER_SYSTEM = 11
    const val PLAYSTATION = 12
    const val NEOGEO_POCKET = 14
    const val GAME_GEAR = 15
    const val GAMECUBE = 16
    const val NINTENDO_DS = 18
    const val WII = 19
    const val PLAYSTATION_2 = 21
    const val ATARI_2600 = 25
    const val ARCADE = 27
    const val DREAMCAST = 40
    const val PSP = 41
    const val WONDERSWAN = 53
    const val NINTENDO_3DS = 62
    const val PC_ENGINE_CD = 76
    const val FAMICOM_DISK_SYSTEM = 81

    /** How [fileName] of Lumen's system [systemId] is matched, or null for a system RetroAchievements doesn't have. */
    fun forSystem(systemId: String, fileName: String): RaSystem? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (systemId) {
            // rcheevos hashes .fds as NES (FDS header skipped); the site lists disk games under their own console
            "nes" -> RaSystem(listOf(NINTENDO, FAMICOM_DISK_SYSTEM), RaHashMethod.NES)
            "snes" -> RaSystem(listOf(SUPER_NINTENDO), RaHashMethod.SNES)
            "n64" -> RaSystem(listOf(NINTENDO_64), RaHashMethod.N64)
            "gb" -> RaSystem(listOf(GAMEBOY), RaHashMethod.WHOLE_FILE)
            "gbc" -> RaSystem(listOf(GAMEBOY_COLOR), RaHashMethod.WHOLE_FILE)
            "gba" -> RaSystem(listOf(GAMEBOY_ADVANCE), RaHashMethod.WHOLE_FILE)
            "megadrive" -> RaSystem(listOf(MEGA_DRIVE), if (ext == "m3u") RaHashMethod.TITLE else RaHashMethod.WHOLE_FILE)
            "mastersystem" -> RaSystem(listOf(MASTER_SYSTEM), RaHashMethod.WHOLE_FILE)
            "gamegear" -> RaSystem(listOf(GAME_GEAR), RaHashMethod.WHOLE_FILE)
            "atari2600" -> RaSystem(listOf(ATARI_2600), RaHashMethod.WHOLE_FILE)
            "ngp" -> RaSystem(listOf(NEOGEO_POCKET), RaHashMethod.WHOLE_FILE)
            "wonderswan" -> RaSystem(listOf(WONDERSWAN), RaHashMethod.WHOLE_FILE)
            "pcengine" -> if (ext == "pce") RaSystem(listOf(PC_ENGINE), RaHashMethod.PC_ENGINE) else RaSystem(listOf(PC_ENGINE_CD), RaHashMethod.TITLE)
            "arcade" -> RaSystem(listOf(ARCADE), RaHashMethod.ARCADE)
            "nds" -> RaSystem(listOf(NINTENDO_DS), RaHashMethod.TITLE)
            "n3ds" -> RaSystem(listOf(NINTENDO_3DS), RaHashMethod.TITLE)
            "gc" -> RaSystem(listOf(GAMECUBE), RaHashMethod.TITLE)
            "wii" -> RaSystem(listOf(WII), RaHashMethod.TITLE)
            "psx" -> RaSystem(listOf(PLAYSTATION), RaHashMethod.TITLE)
            "ps2" -> RaSystem(listOf(PLAYSTATION_2), RaHashMethod.TITLE)
            "psp" -> RaSystem(listOf(PSP), RaHashMethod.TITLE)
            "segacd" -> RaSystem(listOf(SEGA_CD), RaHashMethod.TITLE)
            "dreamcast" -> RaSystem(listOf(DREAMCAST), RaHashMethod.TITLE)
            else -> null
        }
    }
}

/** RetroAchievements' ROM hashes (rcheevos `rc_hash_rom.c`), over a stream so a large ROM is never held in memory. */
object RaHasher {
    /** Larger files aren't hashed (rcheevos hashes only the first 64 MB of them): they are matched by title. */
    const val MAX_HASH_BYTES = 64L * 1024 * 1024

    private const val CHUNK = 64 * 1024

    /**
     * [input]'s hash by [method] for a file of [size] bytes, or null when the method has no content hash, the file is too
     * large, or it isn't what the method expects (an N64 file without a known first byte).
     */
    fun hash(method: RaHashMethod, size: Long, input: InputStream): String? {
        if (size < 0 || size > MAX_HASH_BYTES) return null
        val md5 = MessageDigest.getInstance("MD5")
        when (method) {
            RaHashMethod.TITLE, RaHashMethod.ARCADE -> return null
            RaHashMethod.WHOLE_FILE -> copy(input, md5, null)
            RaHashMethod.NES -> {
                val head = readUpTo(input, 16)
                val headered = size > 16 && head.size == 16 && head[3] == 0x1A.toByte() &&
                    ((head[0] == 'N'.code.toByte() && head[1] == 'E'.code.toByte() && head[2] == 'S'.code.toByte()) ||
                        (head[0] == 'F'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == 'S'.code.toByte()))
                if (!headered) md5.update(head)
                copy(input, md5, null)
            }
            RaHashMethod.SNES -> {
                if (size % 8192 == 512L) skipFully(input, 512)
                copy(input, md5, null)
            }
            RaHashMethod.PC_ENGINE -> {
                if (size and 512L != 0L) skipFully(input, 512)
                copy(input, md5, null)
            }
            RaHashMethod.N64 -> {
                val first = readUpTo(input, 1)
                if (first.isEmpty()) return null
                val swap = when (first[0].toInt() and 0xFF) {
                    0x80, 0xE8, 0x22 -> 0
                    0x37 -> 16
                    0x40 -> 32
                    else -> return null
                }
                copy(SequenceStream(first, input), md5, swap)
            }
        }
        return hex(md5.digest())
    }

    /** The arcade hash: MD5 of the file name without its extension, with FBNeo's subsystem folder (`nes_`...) when in one. */
    fun arcadeHash(fileName: String, parentFolder: String?): String {
        val base = if ('.' in fileName) fileName.substringBeforeLast('.') else fileName
        val folder = parentFolder?.lowercase()
        val text = if (folder != null && folder in FBNEO_FOLDERS) "${folder}_$base" else base
        return hex(MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8)))
    }

    /** rcheevos' list of FBNeo subsystem folders whose name goes into an arcade hash. */
    private val FBNEO_FOLDERS = setOf(
        "nes", "fds", "sms", "msx", "ngp", "pce", "chf", "sgx", "tg16", "msx1", "neocd", "coleco", "sg1000", "genesis",
        "gamegear", "megadriv", "pcengine", "channelf", "spectrum", "megadrive", "supergrafx", "zxspectrum", "mastersystem",
        "colecovision",
    )

    fun md5(bytes: ByteArray): String = hex(MessageDigest.getInstance("MD5").digest(bytes))

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    /** Hashes the rest of [input]; [swap] 16 or 32 byte-swaps each whole 4-byte word first (as rcheevos does). */
    private fun copy(input: InputStream, md5: MessageDigest, swap: Int?) {
        val buffer = ByteArray(CHUNK)
        while (true) {
            val read = readFully(input, buffer)
            if (read <= 0) break
            if (swap != null && swap != 0) {
                var i = 0
                while (i + 3 < read) {
                    if (swap == 16) {
                        swapBytes(buffer, i, i + 1)
                        swapBytes(buffer, i + 2, i + 3)
                    } else {
                        swapBytes(buffer, i, i + 3)
                        swapBytes(buffer, i + 1, i + 2)
                    }
                    i += 4
                }
            }
            md5.update(buffer, 0, read)
            if (read < buffer.size) break
        }
    }

    private fun swapBytes(b: ByteArray, x: Int, y: Int) {
        val t = b[x]
        b[x] = b[y]
        b[y] = t
    }

    /** Fills [buffer] as far as the stream goes (a whole chunk unless it ends), so word swaps never straddle reads. */
    private fun readFully(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read < 0) break
            total += read
        }
        return total
    }

    private fun readUpTo(input: InputStream, count: Int): ByteArray {
        val buffer = ByteArray(count)
        val read = readFully(input, buffer)
        return if (read == count) buffer else buffer.copyOf(read)
    }

    private fun skipFully(input: InputStream, count: Int) {
        readUpTo(input, count)
    }

    /** [head] then the rest of [rest]. */
    private class SequenceStream(private val head: ByteArray, private val rest: InputStream) : InputStream() {
        private var pos = 0
        override fun read(): Int = if (pos < head.size) head[pos++].toInt() and 0xFF else rest.read()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (pos < head.size) {
                val n = minOf(len, head.size - pos)
                System.arraycopy(head, pos, b, off, n)
                pos += n
                return n
            }
            return rest.read(b, off, len)
        }
    }
}

/** Titles as compared between a ROM and RetroAchievements' game list. */
object RaTitles {
    private val TAGS = Regex("\\s*[\\[(][^\\])]*[\\])]")
    private val MARKS = Regex("\\p{M}+")
    private val NON_ALNUM = Regex("[^a-z0-9]+")

    /** "Legend of Zelda, The - ..." (No-Intro's article order). */
    private val COMMA_THE = Regex(",\\s*the\\b")

    /**
     * Lower case without tags (`(USA)`, `[!]`), accents, punctuation, spaces or a leading/trailing "the":
     * `Legend of Zelda, The - A Link to the Past (USA)` and `The Legend of Zelda: A Link to the Past` both become
     * `legendofzeldaalinktothepast`.
     */
    fun normalize(title: String): String {
        var s = Normalizer.normalize(title, Normalizer.Form.NFD).replace(MARKS, "").lowercase()
        s = s.replace(TAGS, " ").replace(COMMA_THE, " ").replace("&", " and ")
        s = s.replace(NON_ALNUM, " ").trim()
        if (s.startsWith("the ")) s = s.removePrefix("the ")
        return s.replace(" ", "")
    }

    /**
     * The names one RetroAchievements entry goes by, normalized: `~Homebrew~`-style marks dropped and `A | B` split. Hacks
     * and subsets (`[Subset - Bonus]`) are other games and give none.
     */
    fun raNames(raTitle: String): List<String> {
        if (raTitle.startsWith("~Hack~", ignoreCase = true) || raTitle.contains("[Subset", ignoreCase = true)) return emptyList()
        val clean = raTitle.replace(Regex("~[^~]*~"), " ")
        return clean.split('|').map(::normalize).filter { it.isNotEmpty() }
    }
}
