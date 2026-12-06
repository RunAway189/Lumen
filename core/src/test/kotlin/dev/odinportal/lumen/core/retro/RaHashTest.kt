package dev.odinportal.lumen.core.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.MessageDigest

/** RetroAchievements' hash rules (docs.retroachievements.org "Game Identification", rcheevos rc_hash_rom.c). */
class RaHashTest {
    private fun md5(bytes: ByteArray): String = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun hash(method: RaHashMethod, bytes: ByteArray) = RaHasher.hash(method, bytes.size.toLong(), ByteArrayInputStream(bytes))

    private fun body(size: Int, seed: Int = 7) = ByteArray(size) { ((it * 31 + seed) and 0xFF).toByte() }

    @Test
    fun md5IsTheStandardOne() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", RaHasher.md5(ByteArray(0)))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", RaHasher.md5("abc".toByteArray()))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", hash(RaHashMethod.WHOLE_FILE, "abc".toByteArray()))
    }

    @Test
    fun wholeFileHashesEveryByteAcrossChunks() {
        val rom = body(200_000)
        assertEquals(md5(rom), hash(RaHashMethod.WHOLE_FILE, rom))
    }

    @Test
    fun nesSkipsTheInesHeaderOnly() {
        val prg = body(40_960)
        val header = byteArrayOf('N'.code.toByte(), 'E'.code.toByte(), 'S'.code.toByte(), 0x1A) + ByteArray(12) { 1 }
        assertEquals(md5(prg), hash(RaHashMethod.NES, header + prg))
        // no header: the whole file
        assertEquals(md5(prg), hash(RaHashMethod.NES, prg))
        // "NES" without 0x1A is not a header
        val notHeader = byteArrayOf('N'.code.toByte(), 'E'.code.toByte(), 'S'.code.toByte(), 0x00) + prg
        assertEquals(md5(notHeader), hash(RaHashMethod.NES, notHeader))
    }

    @Test
    fun nesSkipsAnFdsHeaderToo() {
        val disk = body(65_500)
        val header = byteArrayOf('F'.code.toByte(), 'D'.code.toByte(), 'S'.code.toByte(), 0x1A) + ByteArray(12)
        assertEquals(md5(disk), hash(RaHashMethod.NES, header + disk))
    }

    @Test
    fun snesSkipsA512ByteCopierHeaderWhenTheSizeSaysSo() {
        val rom = body(8192 * 4)
        assertEquals(md5(rom), hash(RaHashMethod.SNES, ByteArray(512) { 9 } + rom))
        assertEquals(md5(rom), hash(RaHashMethod.SNES, rom))
        // 511 over: not a header
        val odd = ByteArray(511) + rom
        assertEquals(md5(odd), hash(RaHashMethod.SNES, odd))
    }

    @Test
    fun pcEngineSkipsTheHeaderWhenThe512BitIsSet() {
        val rom = body(131_072)
        assertEquals(md5(rom), hash(RaHashMethod.PC_ENGINE, ByteArray(512) + rom))
        assertEquals(md5(rom), hash(RaHashMethod.PC_ENGINE, rom))
    }

    @Test
    fun n64HashesTheBigEndianFormWhateverTheFileOrder() {
        // a .z64 starts 80 37 12 40; past the 64 KB chunk so a swap never straddles a read
        val z64 = byteArrayOf(0x80.toByte(), 0x37, 0x12, 0x40) + body(140_000 - 4)
        val v64 = z64.copyOf().also { b -> for (i in 0 until b.size - 1 step 2) { val t = b[i]; b[i] = b[i + 1]; b[i + 1] = t } }
        val n64 = z64.copyOf().also { b ->
            for (i in 0 until b.size - 3 step 4) {
                val a0 = b[i]; val a1 = b[i + 1]
                b[i] = b[i + 3]; b[i + 1] = b[i + 2]; b[i + 2] = a1; b[i + 3] = a0
            }
        }
        assertEquals(0x37, v64[0].toInt())
        assertEquals(0x40, n64[0].toInt())
        val expected = md5(z64)
        assertEquals(expected, hash(RaHashMethod.N64, z64))
        assertEquals(expected, hash(RaHashMethod.N64, v64))
        assertEquals(expected, hash(RaHashMethod.N64, n64))
    }

    @Test
    fun aFileThatIsntAnN64RomHasNoHash() {
        assertNull(hash(RaHashMethod.N64, byteArrayOf(0x12, 0x34, 0x56, 0x78)))
    }

    @Test
    fun filesOverTheLimitAndTitleSystemsArentHashed() {
        assertNull(RaHasher.hash(RaHashMethod.WHOLE_FILE, RaHasher.MAX_HASH_BYTES + 1, ByteArrayInputStream(ByteArray(4))))
        assertNull(hash(RaHashMethod.TITLE, body(100)))
    }

    @Test
    fun arcadeHashesTheNameWithoutExtensionAndFbneoFolders() {
        assertEquals(md5("galaga".toByteArray()), RaHasher.arcadeHash("galaga.zip", "arcade"))
        assertEquals(md5("nes_smb".toByteArray()), RaHasher.arcadeHash("smb.zip", "NES"))
        // case matters (rcheevos hashes the name as it is)
        assertNotEquals(RaHasher.arcadeHash("Galaga.zip", null), RaHasher.arcadeHash("galaga.zip", null))
    }
}
