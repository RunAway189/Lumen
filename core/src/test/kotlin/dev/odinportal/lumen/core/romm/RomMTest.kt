package dev.odinportal.lumen.core.romm

import dev.odinportal.lumen.core.library.Emulation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A RomM server's answers (RomM 4's shapes, backend/endpoints) as Lumen reads them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RomMTest {
    @Test
    fun platformsMapToLumensSystemsAndOthersAreLeftOut() {
        val platforms = RomMApi.parsePlatforms(
            """[{"id":1,"slug":"gbc","fs_slug":"gbc","name":"Game Boy Color","igdb_slug":"gbc","rom_count":3,"custom_name":null},
               {"id":2,"slug":"ngc","fs_slug":"gamecube","name":"GameCube","igdb_slug":"ngc","rom_count":1},
               {"id":3,"slug":"win","fs_slug":"win","name":"PC","igdb_slug":"win","rom_count":9}]""",
        )
        assertEquals(listOf("gbc", "gc", null), platforms.map { RomMApi.systemFor(it)?.id })
        assertEquals("Game Boy Color", platforms[0].name)
    }

    @Test
    fun aPageOfRomsAndAnOlderServersPlainListBothRead() {
        val (page, total) = RomMApi.parseRoms(
            """{"items":[{"id":11,"name":"uCity","fs_name":"uCity.gbc","fs_size_bytes":131072,"platform_id":1,"has_multiple_files":false},
                         {"id":12,"name":null,"fs_name":"Some Game (USA).gbc","fs_size_bytes":5,"platform_id":1}],"total":2,"limit":500,"offset":0}""",
        )
        assertEquals(2, total)
        assertEquals(listOf("uCity", "Some Game"), page.map { it.name })
        val (list, none) = RomMApi.parseRoms("""[{"id":1,"fs_name":"a.nes","platform_id":2}]""")
        assertNull(none)
        assertEquals("a.nes", list.single().fileName)
    }

    /** What RomM's scan found comes with the list (fork): its IGDB and SteamGridDB games, text and pictures. */
    @Test
    fun aRomCarriesWhatRomMsScanFound() {
        val (page, _) = RomMApi.parseRoms(
            """{"items":[{"id":7,"name":"Disney's Aladdin","fs_name":"Aladdin (USA).sfc","platform_id":3,"igdb_id":1150,"sgdb_id":null,
                "summary":"A street rat.","path_cover_large":"/assets/romm/resources/roms/3/7/cover/big.png?ts=1",
                "merged_screenshots":["/assets/romm/resources/roms/3/7/screenshots/0.jpg"],
                "metadatum":{"genres":["Platform"],"developers":["Capcom"],"publishers":["Capcom"],"first_release_date":754444800000}}],"total":1}""",
        )
        val rom = page.single()
        assertEquals(1150L, rom.igdbId)
        assertNull(rom.sgdbId)
        assertEquals("A street rat.", rom.summary)
        assertEquals(listOf("Platform"), rom.genres)
        assertEquals("Capcom", rom.developer)
        assertEquals(754444800000L, rom.releaseMillis)
        assertEquals(listOf("/assets/romm/resources/roms/3/7/screenshots/0.jpg"), rom.screenshotPaths)
        assertEquals("Nov 28, 1993", dev.odinportal.lumen.core.metadata.RomMMetadata.formatDate(rom.releaseMillis!!))
        assertEquals(
            "https://romm.example/assets/romm/resources/x.png",
            dev.odinportal.lumen.core.metadata.RomMMetadata.absolute("https://romm.example/", "/assets/romm/resources/x.png"),
        )
    }

    /** RomM puts the plain date in a cover's address: its space made every ROM's art fail (Aladdin, 2026-12-13). */
    @Test
    fun aCoversAddressWithADateIsMadeValid() {
        val (page, _) = RomMApi.parseRoms(
            """{"items":[{"id":7,"fs_name":"Aladdin (USA).sfc","platform_id":3,
                "path_cover_large":"/assets/romm/resources/roms/3/7/cover/big.png?ts=2026-12-13 14:36:00+00:00",
                "merged_screenshots":["/assets/romm/resources/roms/3/7/screenshots/a b%20c.jpg"]}],"total":1}""",
        )
        val rom = page.single()
        assertEquals("/assets/romm/resources/roms/3/7/cover/big.png?ts=2026-12-13%2014:36:00+00:00", rom.coverPath)
        assertEquals(listOf("/assets/romm/resources/roms/3/7/screenshots/a%20b%20c.jpg"), rom.screenshotPaths)
        assertEquals("romm.example", java.net.URI("https://romm.example").resolve(rom.coverPath!!).host)
    }

    @Test
    fun aRomIsANotInstalledEmulatorGameOfItsSystem() {
        val rom = RomMRom(11, "uCity", "uCity.gbc", 131072, 1, false, null)
        val game = RomMApi.entry("abcd", rom, Emulation.system("gbc")!!, "http://192.168.1.50:8080")
        assertEquals("romm:abcd:11", game.id)
        assertEquals("gbc", game.launchExtras[Emulation.EXTRA_SYSTEM])
        assertTrue(RomMApi.isRomM(game.launchExtras))
        assertEquals(dev.odinportal.lumen.core.library.InstallState.NOT_INSTALLED, game.installState)
    }

    @Test
    fun plainHttpOnlyReachesTheHomeNetwork() {
        for (host in listOf("192.168.1.50", "10.0.0.2", "172.20.1.1", "localhost", "romm.local", "nas", "100.80.1.2")) assertTrue(host, RomMClient.isLocal(host))
        for (host in listOf("romm.example.com", "8.8.8.8", "172.32.0.1")) assertFalse(host, RomMClient.isLocal(host))
        assertEquals("http://192.168.1.50:8080", RomMClient.parseAddress("192.168.1.50:8080/").toString())
        assertNull(RomMClient.parseAddress("  "))
    }

    /** User, 2026-12-14: a game replaced by a newer version showed twice; RomM keeps the old file's record as missing. */
    @Test
    fun aFileGoneFromTheServerIsMarkedMissing() {
        val (page, _) = RomMApi.parseRoms(
            """{"items":[{"id":303,"fs_name":"Mario Kart [v1].xci","platform_id":4,"missing_from_fs":true},
                         {"id":332,"fs_name":"Mario Kart [v2].xci","platform_id":4,"missing_from_fs":false},
                         {"id":333,"fs_name":"Older server.xci","platform_id":4}],"total":3}""",
        )
        assertEquals(listOf(true, false, false), page.map { it.missing })
    }

    /** A server that gives [answers] in turn (status and body) and keeps what it was asked. */
    private fun <T> server(vararg answers: Pair<Int, String>, use: (RomMConfig) -> T): Pair<T, List<String>> {
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1")).use { socket ->
            val thread = kotlin.concurrent.thread {
                for ((status, body) in answers) runCatching {
                    socket.accept().use { client ->
                        val input = client.getInputStream()
                        val head = StringBuilder()
                        while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
                        val length = Regex("Content-Length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
                        asked += head.lines().first() + "|" + String(input.readNBytes(length))
                        client.getOutputStream().write("HTTP/1.1 $status X\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
                    }
                }
            }
            val result = use(RomMConfig("http://127.0.0.1:${socket.localPort}", "paolo", "x"))
            socket.close()
            thread.join(2_000)
            return result to asked.toList()
        }
    }

    private fun library(config: RomMConfig) = RomMLibrary(
        org.robolectric.RuntimeEnvironment.getApplication(),
        RomMStore(PlainCipher, MemoryStorage()).also { kotlinx.coroutines.runBlocking { it.save(config) } },
    )

    private object PlainCipher : dev.odinportal.lumen.core.metadata.SecretCipher {
        override fun encrypt(plaintext: ByteArray) = dev.odinportal.lumen.core.metadata.Sealed(ByteArray(0), plaintext)
        override fun decrypt(sealed: dev.odinportal.lumen.core.metadata.Sealed) = sealed.ciphertext
    }

    private class MemoryStorage : dev.odinportal.lumen.core.metadata.SealedStorage {
        private val kept = mutableMapOf<String, dev.odinportal.lumen.core.metadata.Sealed?>()
        override suspend fun read(name: String) = kept[name]
        override suspend fun write(name: String, sealed: dev.odinportal.lumen.core.metadata.Sealed?) {
            kept[name] = sealed
        }
    }

    private val copy = RomMCopy(7, "Crash.chd", 5)

    /** User, 2026-12-14: the entry and its file go, after a look that the id still is that file. */
    @Test
    fun deleteAsksForTheEntryAndItsFile() {
        val (problem, asked) = server(200 to """{"id":7,"fs_name":"Crash.chd"}""", 200 to """{"successful_items":1,"failed_ids":[],"errors":[]}""") {
            kotlinx.coroutines.runBlocking { library(it).delete(copy) }
        }
        assertNull(problem)
        assertEquals("GET /api/roms/7 HTTP/1.1|", asked[0])
        assertEquals("POST /api/roms/delete HTTP/1.1", asked[1].substringBefore('|'))
        val body = org.json.JSONObject(asked[1].substringAfter('|'))
        assertEquals("[7]", body.getJSONArray("roms").toString())
        assertEquals("[7]", body.getJSONArray("delete_from_fs").toString())
    }

    @Test
    fun anotherFileUnderThatIdIsNotDeleted() {
        val (problem, asked) = server(200 to """{"id":7,"fs_name":"Another.chd"}""") { kotlinx.coroutines.runBlocking { library(it).delete(copy) } }
        assertEquals("The game changed on the server. Try again.", problem)
        assertEquals(1, asked.size)
    }

    @Test
    fun aRefusalOrAFailureIsSaid() {
        val rom = 200 to """{"id":7,"fs_name":"Crash.chd"}"""
        val (refused) = server(rom, 403 to "{}") { kotlinx.coroutines.runBlocking { library(it).delete(copy) } }
        assertEquals("Your RomM sign-in can't delete games. It needs permission to modify ROMs.", refused)
        val (failed) = server(rom, 200 to """{"successful_items":0,"failed_ids":[7],"errors":["x"]}""") { kotlinx.coroutines.runBlocking { library(it).delete(copy) } }
        assertEquals("The server couldn't delete the game.", failed)
        val (moved, asked) = server(rom, 302 to "") { kotlinx.coroutines.runBlocking { library(it).delete(copy) } }
        assertEquals("The server answered 302.", moved)
        assertEquals("never asked again elsewhere", 2, asked.size)
    }

    /** Which file of the server a library game is: by its id, its name, or a Switch game's title ID; never one that is gone. */
    @Test
    fun aGamesCopyOnTheServerIsFound() {
        val platforms = 200 to """[{"id":4,"slug":"switch","fs_slug":"switch","name":"Switch","rom_count":3}]"""
        val roms = 200 to """{"items":[{"id":1,"fs_name":"DK [01009D901BC56000][v65536].xci","fs_size_bytes":9,"platform_id":4},
            {"id":2,"fs_name":"Old.nsp","platform_id":4,"missing_from_fs":true}],"total":2}"""
        val (found) = server(platforms, roms) { config ->
            val library = library(config)
            fun copyOf(vararg extras: Pair<String, String>) = kotlinx.coroutines.runBlocking { library.copyOf(mapOf(Emulation.EXTRA_SYSTEM to "switch", *extras)) }
            listOf(
                copyOf(RomMApi.EXTRA_ROM_ID to "1"),
                copyOf(Emulation.EXTRA_DOCUMENT_ID to "SD:ROMs/switch/DK [01009D901BC56000][v65536].xci"),
                copyOf(Emulation.EXTRA_DOCUMENT_ID to "SD:Peanuts Native/01009D901BC56000/DK.nup"),
                copyOf(Emulation.EXTRA_DOCUMENT_ID to "SD:ROMs/switch/Old.nsp"),
                copyOf(Emulation.EXTRA_DOCUMENT_ID to "SD:ROMs/switch/Other.nsp"),
            )
        }
        assertEquals(listOf(1, 1, 1, null, null), found.map { it?.romId })
        assertEquals(9L, found.first()?.sizeBytes)
    }

    /** User, 2026-12-15: Bionic Commando, deleted from the device, has to be there to install, also while the server is away. */
    @Test
    fun theLastListStandsWhileTheServerDoesNotAnswer() {
        val platforms = 200 to """[{"id":4,"slug":"nes","fs_slug":"nes","name":"NES","rom_count":2}]"""
        val roms = 200 to """{"items":[{"id":7,"fs_name":"Bionic Commando.nes","name":"Bionic Commando","platform_id":4},
            {"id":8,"fs_name":"Contra.nes","name":"Contra","platform_id":4}],"total":2}"""
        val deleted = listOf(200 to """{"id":8,"fs_name":"Contra.nes"}""", 200 to """{"successful_items":1,"failed_ids":[]}""")
        server(platforms, roms, *deleted.toTypedArray()) { config ->
            kotlinx.coroutines.runBlocking {
                val library = library(config)
                val both = mapOf("nes" to setOf("bionic commando.nes", "contra.nes"))
                assertNull("nothing listed yet", library.known(both))
                assertEquals(emptyList<String>(), library.discover(both).map { it.title })
                val contraOnly = mapOf("nes" to setOf("contra.nes"))
                assertEquals(listOf("Bionic Commando"), library.known(contraOnly)?.map { it.title })
                assertNull(library.delete(RomMCopy(8, "Contra.nes", 1)))
                // the server has no answer left
                assertEquals("without the one deleted there", listOf("Bionic Commando"), library.discover(emptyMap()).map { it.title })
                // a start in airplane mode
                val restarted = library(config)
                assertEquals(listOf("Bionic Commando"), restarted.discover(emptyMap()).map { it.title })
                assertEquals(library.known(emptyMap()), restarted.known(emptyMap()))
                assertNull("another server's", library(config.copy(address = "http://127.0.0.1:1")).known(emptyMap()))
                library.disconnect()
                assertNull(library(config).known(emptyMap()))
                assertNull(library.known(emptyMap()))
            }
        }
    }
}
