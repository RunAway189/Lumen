package dev.odinportal.lumen.core.library

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/**
 * How Lumen starts a game in an emulator: launch shapes from ES-DE's MIT-licensed `es_find_rules.xml` /
 * `es_systems.xml` (docs/INTEGRATIONS.md 3.8). [SAF] emulators get the ROM's document URI with a read grant; RetroArch
 * needs the file's path on storage and the core to use.
 */
sealed interface EmulatorLaunch {
    val packageName: String

    /** The file types it opens, lower case without the dot; null: every type its system lists. */
    val extensions: Set<String>? get() = null

    /** Whether it opens [fileName] (null: a file not known, any). */
    fun opens(fileName: String?): Boolean {
        val types = extensions ?: return true
        val type = fileName?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.isNotEmpty() } ?: return true
        return type in types
    }

    /** RetroArch's `RetroActivityFuture` with `ROM`, `LIBRETRO` (the core) and `CONFIGFILE`. */
    data class RetroArch(override val packageName: String, val core: String) : EmulatorLaunch

    /** An activity given the ROM as a SAF document URI: as the intent's data ([extra] null) or in a string extra. */
    data class Saf(
        override val packageName: String,
        val activity: String,
        val action: String = Intent.ACTION_VIEW,
        val extra: String? = null,
        val categories: List<String> = emptyList(),
        val clearTask: Boolean = false,
        override val extensions: Set<String>? = null,
    ) : EmulatorLaunch

    /**
     * A player-added emulator ([CustomEmulator]): Android's own VIEW of the ROM's document, sent to the app (no activity
     * named), with a read grant.
     */
    data class Open(override val packageName: String) : EmulatorLaunch

    /** An activity given the ROM's path on storage in a string extra (Banana Native's frontend launch: `-e game <path>`). */
    data class Path(
        override val packageName: String,
        val activity: String,
        val extra: String,
        override val extensions: Set<String>? = null,
    ) : EmulatorLaunch
}

/** A console the ROMs folder can hold: its ES-DE folder names, file types and the emulators that play it, best first. */
data class EmuSystem(
    val id: String,
    val name: String,
    val folders: Set<String>,
    val extensions: Set<String>,
    val emulators: List<EmulatorLaunch>,
    /** IGDB's platform slugs for it (`igdb.com/platforms/<slug>`): art is looked up only among games on them. */
    val igdbPlatforms: Set<String> = emptySet(),
)

object Emulation {
    private val RETROARCH_PACKAGES = listOf("com.retroarch.aarch64", "com.retroarch", "com.retroarch.ra32")
    private const val RETROARCH_ACTIVITY = "com.retroarch.browser.retroactivity.RetroActivityFuture"

    private fun retroArch(core: String) = RETROARCH_PACKAGES.map { EmulatorLaunch.RetroArch(it, core) }

    private val PPSSPP = listOf("org.ppsspp.ppsspp", "org.ppsspp.ppssppgold").map { EmulatorLaunch.Saf(it, "org.ppsspp.ppsspp.PpssppActivity") }
    private val DOLPHIN = listOf("org.dolphinemu.dolphinemu", "org.mm.jr").map {
        EmulatorLaunch.Saf(it, "org.dolphinemu.dolphinemu.ui.main.TvMainActivity", Intent.ACTION_MAIN, "AutoStartFile", listOf("android.intent.category.LEANBACK_LAUNCHER"))
    }
    private val DUCKSTATION = EmulatorLaunch.Saf("com.github.stenzek.duckstation", "com.github.stenzek.duckstation.EmulationActivity", Intent.ACTION_MAIN, "bootPath", clearTask = true)
    private val NETHERSX2 = EmulatorLaunch.Saf("xyz.aethersx2.android", "xyz.aethersx2.android.EmulationActivity", Intent.ACTION_MAIN, "bootPath", clearTask = true)
    private val MELONDS = EmulatorLaunch.Saf("me.magnum.melonds", "me.magnum.melonds.ui.emulator.EmulatorActivity", "me.magnum.melonds.LAUNCH_ROM", "uri")
    private val FLYCAST = EmulatorLaunch.Saf("com.flycast.emulator", "com.flycast.emulator.MainActivity")
    private val AZAHAR = EmulatorLaunch.Saf("org.azahar_emu.azahar", "org.citra.citra_emu.activities.EmulationActivity")

    // Switch games as native ports (android/FRONTENDS.md, peanuts/docs/LAUNCHERS.md): the exported `<package>.Launch` alias
    // takes the `.nup` (or Peanuts' `.nutshell` entry) by its path in the extra `game`.
    // A dump (.nsp, .xci) is first imported and compiled in the app itself: it doesn't start from here (user, 2026-12-14)
    const val PEANUTS_NATIVE = "dev.nxnative.android.peanuts"
    private val PEANUTS = EmulatorLaunch.Path(PEANUTS_NATIVE, "$PEANUTS_NATIVE.Launch", "game", setOf("nup", "nutshell"))

    // Banana Native is for Switch 2 games only (0.3.54's games all have a Switch 2 title ID, `0400...`, or are Switch 2
    // Editions): a `.nup`, or the plain `.nsp` NSP Box makes; it can't read an .xci
    const val BANANA_NATIVE = "dev.bananative.android"
    private val BANANA = EmulatorLaunch.Path(BANANA_NATIVE, "$BANANA_NATIVE.Launch", "game", setOf("nup", "nsp"))

    // Eden, its legacy and nightly builds (ES-DE's EDEN and EDEN-NIGHTLY rules) and the Eden Duo fork (Eden's
    // docs/user/ThirdParty.md): the yuzu activity, given the game's document with the action ES-DE uses; they play dumps,
    // not the native ports' .nup
    private const val EDEN = "dev.eden.eden_emulator"
    private const val EDEN_LEGACY = "dev.legacy.eden_emulator"
    private const val EDEN_NIGHTLY = "dev.eden.eden_emulator.nightly"
    private const val EDEN_LEGACY_NIGHTLY = "dev.legacy.eden_emulator.nightly"
    private const val EDEN_DUO = "dev.igawa6.edenduo"
    private val SWITCH_DUMPS = setOf("nsp", "xci", "nsz", "xcz")
    // The game alone in the app's task: with Eden's own screen open under it, closing the game left the player in Eden
    // instead of back here (user, 2026-12-14).
    private val EDEN_FAMILY = listOf(EDEN, EDEN_NIGHTLY, EDEN_LEGACY, EDEN_LEGACY_NIGHTLY, EDEN_DUO).map {
        EmulatorLaunch.Saf(it, "org.yuzu.yuzu_emu.activities.EmulationActivity", "android.nfc.action.TECH_DISCOVERED", clearTask = true, extensions = SWITCH_DUMPS)
    }

    // Kenji-NX (ES-DE's KENJI-NX rule): its own action, the ROM's document URI in `bootPath`
    private const val KENJI_NX = "org.kenjinx.android"
    private val KENJI = EmulatorLaunch.Saf(KENJI_NX, "$KENJI_NX.MainActivity", "org.kenjinx.android.LAUNCH_GAME", "bootPath", extensions = setOf("nsp", "xci"))

    val systems: List<EmuSystem> = listOf(
        EmuSystem("nes", "NES", setOf("nes", "famicom"), setOf("nes", "fds", "unf", "unif"), retroArch("fceumm"), setOf("nes")),
        EmuSystem("snes", "SNES", setOf("snes", "sfc", "superfamicom"), setOf("sfc", "smc", "swc", "fig", "bs"), retroArch("snes9x"), setOf("snes")),
        EmuSystem("n64", "Nintendo 64", setOf("n64"), setOf("n64", "z64", "v64"), retroArch("mupen64plus_next_gles3"), setOf("n64")),
        EmuSystem("gb", "Game Boy", setOf("gb"), setOf("gb"), retroArch("gambatte"), setOf("gb")),
        EmuSystem("gbc", "Game Boy Color", setOf("gbc"), setOf("gbc"), retroArch("gambatte"), setOf("gbc")),
        EmuSystem("gba", "Game Boy Advance", setOf("gba"), setOf("gba"), retroArch("mgba"), setOf("gba")),
        EmuSystem("nds", "Nintendo DS", setOf("nds"), setOf("nds"), listOf(MELONDS) + retroArch("melondsds"), setOf("nds")),
        // a dump plays in Eden first, a native port's .nup only in Peanuts ([EmulatorLaunch.extensions])
        EmuSystem("switch", "Nintendo Switch", setOf("switch", "nx", "nsw", "nintendoswitch", "peanutsnative"), setOf("nup", "nutshell") + SWITCH_DUMPS, EDEN_FAMILY + KENJI + PEANUTS, setOf("switch")),
        EmuSystem("switch2", "Nintendo Switch 2", setOf("switch2", "ns2", "nsw2", "nintendoswitch2", "banananative"), setOf("nup") + SWITCH_DUMPS, listOf(BANANA), setOf("switch-2")),
        EmuSystem("n3ds", "Nintendo 3DS", setOf("n3ds", "3ds"), setOf("3ds", "cci", "cxi", "3dsx", "app"), listOf(AZAHAR), setOf("3ds")),
        EmuSystem("gc", "GameCube", setOf("gc", "gamecube"), setOf("iso", "gcm", "gcz", "rvz", "ciso"), DOLPHIN, setOf("ngc")),
        EmuSystem("wii", "Wii", setOf("wii"), setOf("iso", "wbfs", "wad", "rvz"), DOLPHIN, setOf("wii")),
        EmuSystem("psx", "PlayStation", setOf("psx", "ps1", "playstation"), setOf("chd", "cue", "pbp", "m3u", "ccd", "iso", "img"), listOf(DUCKSTATION) + retroArch("swanstation"), setOf("ps")),
        EmuSystem("ps2", "PlayStation 2", setOf("ps2"), setOf("chd", "iso", "cso", "gz"), listOf(NETHERSX2), setOf("ps2")),
        EmuSystem("psp", "PSP", setOf("psp"), setOf("iso", "cso", "pbp", "chd"), PPSSPP + retroArch("ppsspp"), setOf("psp")),
        EmuSystem("megadrive", "Mega Drive", setOf("megadrive", "genesis"), setOf("md", "gen", "smd", "bin"), retroArch("genesis_plus_gx"), setOf("genesis-slash-megadrive")),
        EmuSystem("mastersystem", "Master System", setOf("mastersystem", "sms"), setOf("sms"), retroArch("genesis_plus_gx"), setOf("sms")),
        EmuSystem("gamegear", "Game Gear", setOf("gamegear", "gg"), setOf("gg"), retroArch("genesis_plus_gx"), setOf("gamegear")),
        EmuSystem("segacd", "Sega CD", setOf("segacd", "megacd"), setOf("chd", "cue"), retroArch("genesis_plus_gx"), setOf("sega-cd")),
        EmuSystem("dreamcast", "Dreamcast", setOf("dreamcast", "dc"), setOf("chd", "cdi", "gdi"), listOf(FLYCAST) + retroArch("flycast"), setOf("dc")),
        EmuSystem("pcengine", "PC Engine", setOf("pcengine", "tg16", "turbografx16"), setOf("pce", "chd", "cue"), retroArch("mednafen_pce_fast"), setOf("turbografx16--1")),
        EmuSystem("atari2600", "Atari 2600", setOf("atari2600"), setOf("a26", "bin"), retroArch("stella"), setOf("atari2600")),
        EmuSystem("arcade", "Arcade", setOf("arcade", "fbneo", "mame"), setOf("zip", "7z"), retroArch("fbneo"), setOf("arcade")),
        EmuSystem("ngp", "Neo Geo Pocket", setOf("ngp", "ngpc"), setOf("ngp", "ngc"), retroArch("mednafen_ngp"), setOf("neo-geo-pocket", "neo-geo-pocket-color")),
        EmuSystem("wonderswan", "WonderSwan", setOf("wonderswan", "wonderswancolor", "ws", "wsc"), setOf("ws", "wsc"), retroArch("mednafen_wswan"), setOf("wonderswan", "wonderswan-color")),
    )

    /** The emulators the player added ([CustomEmulator]), kept here from the library's last scan so a launch needs no settings. */
    @Volatile
    var custom: List<CustomEmulator> = emptyList()

    /** [system]'s emulators: the ones Lumen knows, best first, then the player's own (an app already there isn't added twice). */
    fun emulatorsOf(system: EmuSystem): List<EmulatorLaunch> {
        val own = custom.filter { it.systemId == system.id }.map(CustomEmulator::launch)
        return system.emulators + own.filter { added -> system.emulators.none { it.packageName == added.packageName } }
    }

    private val byFolder: Map<String, EmuSystem> = systems.flatMap { s -> s.folders.map { it to s } }.toMap()

    /** Emulator apps: games run in them, they aren't games themselves (kept out of the Android tab). */
    private val knownEmulatorPackages: Set<String> = systems.flatMap { s -> s.emulators.map { it.packageName } }.toSet()
    val emulatorPackages: Set<String> get() = knownEmulatorPackages + custom.map { it.packageName }

    fun system(id: String): EmuSystem? = systems.firstOrNull { it.id == id }

    /** For a ROM ([source] EMULATION), the IGDB platforms its art must come from; null for any other game. */
    fun igdbPlatformsFor(source: String, launchExtras: Map<String, String>): Set<String>? {
        if (source != GameSource.EMULATION.name) return null
        return launchExtras[EXTRA_SYSTEM]?.let(::system)?.igdbPlatforms?.takeIf { it.isNotEmpty() }
    }

    /**
     * The system an ES-DE style folder name (`nes`, `snes`, `psx`...) stands for; case, spaces, dashes and underscores
     * don't count (`Nintendo Switch`, `Peanuts_Native`).
     */
    fun systemForFolder(name: String): EmuSystem? = byFolder[name.lowercase().filter { it.isLetterOrDigit() }]

    // types several kinds of file share (an archive, a disc image): a loose one says nothing about its system
    private val GENERIC_TYPES = setOf("zip", "7z", "gz", "bin", "iso", "img", "app", "m3u")

    // (Switch 2's files have the Switch's types: the title ID tells them apart, [systemForFile])
    private val byOwnType: Map<String, EmuSystem> = systems.filter { it.id != SWITCH_2 }.flatMap { s -> s.extensions.map { it to s } }
        .groupBy({ it.first }, { it.second })
        .filter { (type, owners) -> owners.size == 1 && type !in GENERIC_TYPES }
        .mapValues { it.value.single() }

    /** The system a file outside any system folder belongs to, by a type only that system has (`.nsp`, `.nup`, `.gba`), or null. */
    fun systemForFile(fileName: String): EmuSystem? =
        if (fileName.startsWith('.')) {
            null
        } else {
            byOwnType[fileName.substringAfterLast('.', "").lowercase()]?.let { if (it.id == SWITCH) switchSystem(switchTitleId(fileName)) else it }
        }

    /** The console a Switch title ID belongs to: Switch 2's start with `04`; the Switch without one. */
    fun switchSystem(titleId: String?): EmuSystem? = system(if (titleId?.startsWith("04") == true) SWITCH_2 else SWITCH)

    /** Whether [fileName] is a game file for [system] (`.m3u` playlists over the discs they list are kept, the discs too). */
    fun isGameFile(system: EmuSystem, fileName: String): Boolean =
        !fileName.startsWith('.') && fileName.substringAfterLast('.', "").lowercase() in system.extensions

    /** A ROM's name without its tags and type: `Nova the Squirrel (USA) [!].nes` is `Nova the Squirrel`. */
    fun titleOf(fileName: String): String {
        val base = fileName.substringBeforeLast('.')
        val cleaned = base.replace(Regex("\\s*[\\[(][^\\])]*[\\])]"), "").replace('_', ' ').trim()
        return cleaned.ifEmpty { base }
    }

    /** The first emulator for [system] that's installed, or null. */
    fun installedEmulator(system: EmuSystem, packageManager: PackageManager): EmulatorLaunch? =
        emulatorsOf(system).firstOrNull { Integrations.isInstalled(packageManager, it.packageName) }

    /** Every installed emulator for [system] that opens [fileName] (null: any file), best first. */
    fun installedEmulators(system: EmuSystem, packageManager: PackageManager, fileName: String? = null): List<EmulatorLaunch> =
        emulatorsOf(system).filter { it.opens(fileName) && Integrations.isInstalled(packageManager, it.packageName) }

    /** A ROM's file name from its document id (`primary:ROMs/switch/Game.nsp` is `Game.nsp`). */
    fun fileNameOf(documentId: String?): String? = documentId?.substringAfterLast('/')?.substringAfterLast(':')?.takeIf { it.isNotBlank() }

    /**
     * The emulator a game plays in: its own choice ([gameChoice]), else its system's ([systemChoice]), else the first
     * installed. A choice that isn't installed (or doesn't play [system]) is passed over; null when none is installed.
     */
    fun resolveEmulator(
        system: EmuSystem,
        isInstalled: (String) -> Boolean,
        gameChoice: String? = null,
        systemChoice: String? = null,
        fileName: String? = null,
    ): EmulatorLaunch? {
        // only one that opens this file (Eden can't open a native port's .nup, Peanuts not an .xci)
        val able = emulatorsOf(system).filter { it.opens(fileName) }
        for (choice in listOfNotNull(gameChoice, systemChoice)) {
            able.firstOrNull { it.packageName == choice && isInstalled(it.packageName) }?.let { return it }
        }
        return able.firstOrNull { isInstalled(it.packageName) }
    }

    /**
     * What to say when no installed emulator plays [fileName] ([system]'s file): the apps that would, by name (Eden's
     * nightly and legacy builds go unnamed beside Eden).
     */
    fun missingEmulatorMessage(system: EmuSystem, fileName: String?): String {
        val builds = setOf(EDEN_NIGHTLY, EDEN_LEGACY, EDEN_LEGACY_NIGHTLY)
        val names = emulatorsOf(system).filter { it.opens(fileName) && it.packageName !in builds }.map { emulatorName(it.packageName) }.distinct()
        val type = fileName?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.isNotEmpty() }
        // the console's one app doesn't open this type (Banana Native and an .xci)
        val only = emulatorsOf(system).singleOrNull()
        if (names.isEmpty() && type != null && only?.extensions != null) {
            return "${emulatorName(only.packageName)} opens ${only.extensions.orEmpty().joinToString(" and ") { ".$it" }} files, not .$type."
        }
        if (names.isEmpty()) return "No emulator Lumen knows opens ${type?.let { ".$it" } ?: "this"} files. Add one in Custom emulators."
        val apps = if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + " or " + names.last()
        return "No emulator for ${system.name} is installed. Install $apps."
    }

    /** Whether [packageName] plays compiled Switch games (Peanuts and Banana Native), not only dumps. */
    fun playsCompiledGames(packageName: String): Boolean = packageName == PEANUTS_NATIVE || packageName == BANANA_NATIVE

    /**
     * Whether [packageName] plays games on a screen of their own, apart from its game list, that a launch starts afresh
     * ([EmulatorLaunch.Saf.clearTask]): back on its list, no game is open in it.
     */
    fun hasOwnGameScreen(packageName: String): Boolean =
        systems.any { system -> system.emulators.any { it is EmulatorLaunch.Saf && it.clearTask && it.packageName == packageName } }

    /** The emulator app's name for players: RetroArch, DuckStation... (its package when Lumen doesn't know it). */
    fun emulatorName(packageName: String): String = when {
        packageName.startsWith("com.retroarch") -> "RetroArch"
        packageName.startsWith("org.ppsspp") -> "PPSSPP"
        packageName == "org.dolphinemu.dolphinemu" || packageName == "org.mm.jr" -> "Dolphin"
        packageName == "com.github.stenzek.duckstation" -> "DuckStation"
        packageName == "xyz.aethersx2.android" -> "NetherSX2"
        packageName == "me.magnum.melonds" -> "melonDS"
        packageName == "com.flycast.emulator" -> "Flycast"
        packageName == "org.azahar_emu.azahar" -> "Azahar"
        packageName == PEANUTS_NATIVE -> "Peanuts Native"
        packageName == BANANA_NATIVE -> "Banana Native"
        packageName == EDEN -> "Eden"
        packageName == EDEN_NIGHTLY -> "Eden Nightly"
        packageName == EDEN_LEGACY -> "Eden Legacy"
        packageName == EDEN_LEGACY_NIGHTLY -> "Eden Legacy Nightly"
        packageName == EDEN_DUO -> "Eden Duo"
        packageName == KENJI_NX -> "Kenji-NX"
        else -> custom.firstOrNull { it.packageName == packageName }?.label ?: packageName
    }

    /** [packageName]'s name among [shown]: two of the same name (RetroArch 64 and 32-bit) also say their package. */
    fun emulatorLabel(packageName: String, shown: List<String>): String {
        val name = emulatorName(packageName)
        val clash = shown.any { it != packageName && emulatorName(it) == name }
        return if (clash && name != packageName) "$name ($packageName)" else name
    }

    /**
     * The ROM's path on shared storage from its SAF document id (`primary:ROMs/nes/x.nes` is
     * `/storage/emulated/0/ROMs/nes/x.nes`; a card's `1234-ABCD:...` is under `/storage/1234-ABCD`), for emulators that
     * open files by path; null for a document that isn't on local storage.
     */
    fun storagePath(documentId: String): String? {
        val volume = documentId.substringBefore(':', "")
        val path = documentId.substringAfter(':', "")
        if (volume.isEmpty() || path.isEmpty()) return null
        return if (volume == "primary") "/storage/emulated/0/$path" else "/storage/$volume/$path"
    }

    /** The launch intent for a ROM: its document [uri] (Lumen holds read access to the folder) and [documentId]. */
    fun intent(emulator: EmulatorLaunch, uri: Uri, documentId: String, title: String): Intent = when (emulator) {
        is EmulatorLaunch.RetroArch -> {
            val path = requireNotNull(storagePath(documentId)) { "$title isn't on this device's storage, so RetroArch can't open it" }
            Intent(Intent.ACTION_MAIN)
                .setComponent(ComponentName(emulator.packageName, RETROARCH_ACTIVITY))
                .putExtra("ROM", path)
                .putExtra("LIBRETRO", "/data/data/${emulator.packageName}/cores/${emulator.core}_libretro_android.so")
                .putExtra("CONFIGFILE", "/storage/emulated/0/Android/data/${emulator.packageName}/files/retroarch.cfg")
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        is EmulatorLaunch.Open -> Intent(Intent.ACTION_VIEW)
            .setPackage(emulator.packageName)
            .setDataAndType(uri, "application/octet-stream")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        is EmulatorLaunch.Path -> {
            val path = requireNotNull(storagePath(documentId)) { "$title isn't on this device's storage, so ${emulatorName(emulator.packageName)} can't open it" }
            val intent = Intent(Intent.ACTION_VIEW)
                .setComponent(ComponentName(emulator.packageName, emulator.activity))
                .putExtra(emulator.extra, path)
            // a Peanuts frontend entry (`<name> [<title ID>].nutshell`) is a game already on its Home: its title ID too, which
            // every version reads (seen on the device: a Peanuts build without .nutshell support took the entry for a dump)
            nutshellTitleId(path)?.let { intent.putExtra("title_id", it) }
            intent
        }
        is EmulatorLaunch.Saf -> {
            val intent = Intent(emulator.action).setComponent(ComponentName(emulator.packageName, emulator.activity))
            emulator.categories.forEach(intent::addCategory)
            if (emulator.extra == null) {
                intent.setDataAndType(uri, "application/octet-stream")
            } else {
                intent.putExtra(emulator.extra, uri.toString())
                intent.clipData = android.content.ClipData.newRawUri(title, uri)
            }
            if (emulator.clearTask) intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    const val SWITCH = "switch"
    const val SWITCH_2 = "switch2"
    private val SWITCHES = setOf(SWITCH, SWITCH_2)

    /** The folder Peanuts Native builds its games in, at the top of a storage volume: a folder per title ID with the game's `.nup`. */
    const val PEANUTS_FOLDER = "Peanuts Native"

    private val SWITCH_TITLE_ID = Regex("0[14][0-9A-Fa-f]{14}")
    private val TAGGED_TITLE_ID = Regex("""\[(0[14][0-9A-Fa-f]{14})]""")
    private val COMPILED_TYPES = setOf("nup", "nutshell")

    /** Whether a folder is named after a Switch title ID (`0100152000022000`), as those of [PEANUTS_FOLDER] are. */
    fun isSwitchTitleFolder(name: String): Boolean = SWITCH_TITLE_ID.matches(name)

    /**
     * The title ID of the Switch game at [path] (a file name, a path or a document id): in its name (`Game [0100...].nsp`),
     * else its folder's name. One game has the same one in every version, dumped or compiled; null when neither says it.
     */
    fun switchTitleId(path: String): String? {
        TAGGED_TITLE_ID.find(path.substringAfterLast('/'))?.let { return it.groupValues[1].uppercase() }
        return path.substringBeforeLast('/', "").substringAfterLast('/').substringAfterLast(':').takeIf(::isSwitchTitleFolder)?.uppercase()
    }

    /**
     * The same key for every version of a Switch or Switch 2 game, from its launch data (a file here, or one on the RomM
     * server); null for any other. A Switch 2 Edition can carry the Switch game's title ID, so the console counts too.
     */
    fun switchGameKey(launchExtras: Map<String, String>): String? {
        val system = launchExtras[EXTRA_SYSTEM]?.takeIf { it in SWITCHES } ?: return null
        val file = launchExtras[EXTRA_DOCUMENT_ID] ?: launchExtras[dev.odinportal.lumen.core.romm.RomMApi.EXTRA_FILE]
        return file?.let { switchGameKey(system, it) }
    }

    /** [switchGameKey] of the file at [path] in [systemId]'s games. */
    fun switchGameKey(systemId: String, path: String): String? =
        if (systemId in SWITCHES) switchTitleId(path)?.let { "$systemId:$it" } else null

    /**
     * The app a Switch game on this device plays in (Eden for a dump, Peanuts for a compiled game, Banana for Switch 2);
     * null for any other game, one only on the RomM server, and one no installed app opens.
     */
    fun switchPlayer(game: GameEntry): String? = game.packageName.takeIf {
        it.isNotEmpty() && game.source == GameSource.EMULATION && game.installState != InstallState.NOT_INSTALLED && game.launchExtras[EXTRA_SYSTEM] in SWITCHES
    }

    /** Whether a library game is a Switch game compiled for Peanuts or Banana Native, which plays without its dump. */
    fun isCompiledSwitchGame(launchExtras: Map<String, String>): Boolean =
        launchExtras[EXTRA_SYSTEM] in SWITCHES &&
            fileNameOf(launchExtras[EXTRA_DOCUMENT_ID])?.substringAfterLast('.', "")?.lowercase() in COMPILED_TYPES

    /** Whether a library game is one Peanuts Native compiled: its files are Peanuts' to delete. */
    fun isPeanutsGame(launchExtras: Map<String, String>): Boolean = launchExtras[EXTRA_SYSTEM] == SWITCH && isCompiledSwitchGame(launchExtras)

    /** Whether a library game is the dump of a Switch game on this device, which Peanuts Native could compile. */
    fun isSwitchDump(game: GameEntry): Boolean =
        game.source == GameSource.EMULATION && game.installState != InstallState.NOT_INSTALLED && game.launchExtras[EXTRA_SYSTEM] == SWITCH &&
            game.launchExtras[EXTRA_DOCUMENT_ID] != null && !isCompiledSwitchGame(game.launchExtras)

    /** Whether Peanuts Native is known to play the game of these launch data ([PeanutsGames]). */
    fun peanutsSupports(launchExtras: Map<String, String>): Boolean =
        switchGameKey(launchExtras)?.substringAfter("$SWITCH:", "")?.let(PeanutsGames::supports) == true

    /** The title ID in a Peanuts frontend entry's name (`Game [0100F43008C44000].nutshell`), or null. */
    fun nutshellTitleId(path: String): String? {
        if (!path.endsWith(".nutshell", ignoreCase = true)) return null
        return Regex("""\[([0-9A-Fa-f]{16})]""").findAll(path.substringAfterLast('/')).lastOrNull()?.groupValues?.get(1)?.uppercase()
    }

    const val EXTRA_SYSTEM = "system"
    const val EXTRA_DOCUMENT_ID = "document_id"
    const val EXTRA_DOCUMENT_URI = "document_uri"

    /** The emulator package the game was given at discovery (its choice, the system's, or the first installed). */
    const val EXTRA_EMULATOR = "emulator"

    /** The RetroArch core the game was given at discovery ([resolveCore]): only set when it plays in RetroArch. */
    const val EXTRA_CORE = "core"

    /**
     * The RetroArch cores each system offers (libretro's names, `<core>_libretro_android.so`), its default first: the
     * one [systems] starts it with. Lumen can't see which are installed (RetroArch's cores folder is private, even to
     * Shizuku), so the player picks from these.
     */
    private val RETROARCH_CORES: Map<String, List<String>> = mapOf(
        "nes" to listOf("fceumm", "mesen", "nestopia", "quicknes"),
        "snes" to listOf("snes9x", "snes9x2010", "bsnes", "mesen-s"),
        "n64" to listOf("mupen64plus_next_gles3", "mupen64plus_next_gles2", "parallel_n64"),
        "gb" to listOf("gambatte", "sameboy", "gearboy", "mgba"),
        "gbc" to listOf("gambatte", "sameboy", "gearboy", "mgba"),
        "gba" to listOf("mgba", "vba_next", "vbam", "gpsp"),
        "nds" to listOf("melondsds", "melonds", "desmume", "desmume2015"),
        "psx" to listOf("swanstation", "mednafen_psx_hw", "mednafen_psx", "pcsx_rearmed"),
        "megadrive" to listOf("genesis_plus_gx", "genesis_plus_gx_wide", "picodrive"),
        "mastersystem" to listOf("genesis_plus_gx", "picodrive", "gearsystem", "smsplus"),
        "gamegear" to listOf("genesis_plus_gx", "picodrive", "gearsystem", "smsplus"),
        "segacd" to listOf("genesis_plus_gx", "picodrive"),
        "pcengine" to listOf("mednafen_pce_fast", "mednafen_pce", "mednafen_supergrafx"),
        "atari2600" to listOf("stella", "stella2014"),
        "arcade" to listOf("fbneo", "mame2003_plus", "mame2010"),
        "ngp" to listOf("mednafen_ngp", "race"),
    )

    /** The cores' names for players. */
    private val CORE_NAMES: Map<String, String> = mapOf(
        "fceumm" to "FCEUmm", "mesen" to "Mesen", "nestopia" to "Nestopia", "quicknes" to "QuickNES",
        "snes9x" to "Snes9x", "snes9x2010" to "Snes9x 2010", "bsnes" to "bsnes", "mesen-s" to "Mesen-S",
        "mupen64plus_next_gles3" to "Mupen64Plus-Next (GLES3)", "mupen64plus_next_gles2" to "Mupen64Plus-Next (GLES2)",
        "parallel_n64" to "ParaLLEl N64",
        "gambatte" to "Gambatte", "sameboy" to "SameBoy", "gearboy" to "Gearboy", "mgba" to "mGBA",
        "vba_next" to "VBA Next", "vbam" to "VBA-M", "gpsp" to "gpSP",
        "melondsds" to "melonDS DS", "melonds" to "melonDS", "desmume" to "DeSmuME", "desmume2015" to "DeSmuME 2015",
        "swanstation" to "SwanStation", "mednafen_psx_hw" to "Beetle PSX HW", "mednafen_psx" to "Beetle PSX",
        "pcsx_rearmed" to "PCSX ReARMed", "ppsspp" to "PPSSPP",
        "genesis_plus_gx" to "Genesis Plus GX", "genesis_plus_gx_wide" to "Genesis Plus GX Wide", "picodrive" to "PicoDrive",
        "gearsystem" to "Gearsystem", "smsplus" to "SMS Plus GX", "flycast" to "Flycast",
        "mednafen_pce_fast" to "Beetle PCE Fast", "mednafen_pce" to "Beetle PCE", "mednafen_supergrafx" to "Beetle SuperGrafx",
        "stella" to "Stella", "stella2014" to "Stella 2014",
        "fbneo" to "FinalBurn Neo", "mame2003_plus" to "MAME 2003-Plus", "mame2010" to "MAME 2010",
        "mednafen_ngp" to "Beetle NeoPop", "race" to "RACE", "mednafen_wswan" to "Beetle Cygne",
    )

    /** Whether [packageName] is a RetroArch build. */
    fun isRetroArch(packageName: String?): Boolean = packageName != null && packageName in RETROARCH_PACKAGES

    /** [system]'s RetroArch cores, its default first: empty when RetroArch doesn't play it. */
    fun coresOf(system: EmuSystem): List<String> {
        val default = system.emulators.firstNotNullOfOrNull { (it as? EmulatorLaunch.RetroArch)?.core } ?: return emptyList()
        return RETROARCH_CORES[system.id] ?: listOf(default)
    }

    /** A core's name for players (its libretro name when Lumen doesn't know it). */
    fun coreName(core: String): String = CORE_NAMES[core] ?: core

    /**
     * The RetroArch core a game plays with: its own choice ([gameChoice]), else its system's ([systemChoice]), else the
     * system's default. A choice [system] doesn't offer is passed over; null when RetroArch doesn't play [system].
     */
    fun resolveCore(system: EmuSystem, gameChoice: String? = null, systemChoice: String? = null): String? {
        val cores = coresOf(system)
        return listOfNotNull(gameChoice, systemChoice).firstOrNull { it in cores } ?: cores.firstOrNull()
    }

    /** [emulator] with the core from the game's launch data, when it's RetroArch and [system] offers that core. */
    fun withCore(emulator: EmulatorLaunch, system: EmuSystem, core: String?): EmulatorLaunch =
        if (emulator is EmulatorLaunch.RetroArch && core != null && core in coresOf(system)) emulator.copy(core = core) else emulator
}

/**
 * Games in the ROMs folder the user picked and any other folders added for ROMs (ES-DE's layout: a folder per system,
 * `nes/`, `snes/`, `psx/`...; files in subfolders of a system folder count too, two levels down; see [scan]). Each plays in the emulator the player chose for it or its
 * system ([choicesProvider]), else the first installed one for its system.
 */
class EmulationSource(
    private val context: android.content.Context,
    private val choicesProvider: suspend () -> EmulatorChoices = { EmulatorChoices() },
    /** Games on a server (RomM, [dev.odinportal.lumen.core.romm.RomMLibrary]), given the ROMs folder's file names by system. */
    private val serverGames: suspend (Map<String, Set<String>>) -> List<DiscoveredGame> = { emptyList() },
    /** [serverGames] as the server last listed them, without asking it; null before it did. */
    private val knownServerGames: suspend (Map<String, Set<String>>) -> List<DiscoveredGame>? = { null },
    /** The ROMs folder and the other folders read for ROMs (tree URIs), the ROMs folder first. */
    private val treeUrisProvider: suspend () -> List<String>,
) : LibrarySource {
    override val source = GameSource.EMULATION
    override val providerPackage: String? = null

    override suspend fun discover(): List<DiscoveredGame> = discover {}

    override suspend fun discover(early: suspend (List<DiscoveredGame>) -> Unit): List<DiscoveredGame> {
        val trees = treeUrisProvider().map { SafTree(context, Uri.parse(it)) }
        if (trees.isEmpty()) return serverGames(emptyMap())
        trees.firstOrNull { !it.hasReadGrant() }?.let { lost ->
            error("Lumen lost access to the folder ${Emulation.fileNameOf(lost.rootId) ?: "for ROMs"}. Choose it again in Game sources.")
        }
        val pm = context.packageManager
        val installed = mutableMapOf<String, Boolean>()
        val isInstalled = { pkg: String -> installed.getOrPut(pkg) { Integrations.isInstalled(pm, pkg) } }
        val choices = choicesProvider()
        Emulation.custom = choices.custom
        // a folder inside another one picked too is read once
        val games = trees.flatMap { tree ->
            scan(tree.rootId) { tree.children(it, LABEL) }.map { (system, doc) ->
                entry(system, doc.id, doc.name, tree.documentUri(doc.id).toString(), choices, isInstalled)
            }
        }.distinctBy { it.id }
        val compiled = compiledTitles(games)
        val local = games.groupBy({ it.launchExtras[Emulation.EXTRA_SYSTEM].orEmpty() }) {
            Emulation.fileNameOf(it.launchExtras[Emulation.EXTRA_DOCUMENT_ID]).orEmpty().lowercase()
        }.mapValues { it.value.toSet() }
        // a file added or deleted shows at once: the server's list can take a while (user, 2026-12-15)
        knownServerGames(local)?.let { early(oncePerSwitchTitle(games + it, compiled)) }
        return oncePerSwitchTitle(games + serverGames(local), compiled)
    }

    companion object {
        private const val LABEL = "ROMs"

        /** The Switch games compiled on this device that an installed app plays: [Emulation.switchGameKey] to the entry that stands for it. */
        internal fun compiledTitles(games: List<DiscoveredGame>): Map<String, String> = buildMap {
            for (game in games) {
                if (game.installState != InstallState.INSTALLED || !Emulation.isCompiledSwitchGame(game.launchExtras)) continue
                Emulation.switchGameKey(game.launchExtras)?.let { putIfAbsent(it, game.id) }
            }
        }

        /**
         * [games] with each game of [compiled] once: the compiled one stands for its dump and for the RomM server's, which
         * would only be downloaded again. A dump an emulator plays (Eden) stays: that is another way to play it.
         */
        internal fun oncePerSwitchTitle(games: List<DiscoveredGame>, compiled: Map<String, String>): List<DiscoveredGame> {
            if (compiled.isEmpty()) return games
            return games.filter { game ->
                val kept = Emulation.switchGameKey(game.launchExtras)?.let(compiled::get) ?: return@filter true
                game.id == kept || (game.packageName.isNotEmpty() && !Emulation.playsCompiledGames(game.packageName))
            }
        }

        /**
         * The games in the folder [rootId] ([children] lists a folder): those in its system folders (`nes/`, `switch/`...);
         * all of it as one system's when it is a system folder itself (a `Switch` folder picked on its own); and files at
         * its top of a type only one system has (`Game.nsp` beside the system folders).
         */
        internal fun scan(rootId: String, children: (String) -> List<SafTree.Document>): List<Pair<EmuSystem, SafTree.Document>> {
            Emulation.fileNameOf(rootId)?.let(Emulation::systemForFolder)?.let { system ->
                return collect(children, rootId, system, depth = 0).map { system to it }
            }
            val top = children(rootId)
            val loose = top.filter { !it.isDirectory }.mapNotNull { doc -> Emulation.systemForFile(doc.name)?.let { it to doc } }
            return loose + top.filter { it.isDirectory }.flatMap { folder ->
                // a folder per title ID: Peanuts Native's games, whatever the folder they are in is called
                val system = Emulation.systemForFolder(folder.name)
                    ?: Emulation.switchSystem(folder.name).takeIf { Emulation.isSwitchTitleFolder(folder.name) }
                    ?: return@flatMap emptyList()
                collect(children, folder.id, system, depth = 0).map { system to it }
            }
        }

        private fun collect(listing: (String) -> List<SafTree.Document>, folderId: String, system: EmuSystem, depth: Int): List<SafTree.Document> {
            val children = listing(folderId)
            val files = children.filter { !it.isDirectory && Emulation.isGameFile(system, it.name) }
            // a multi-disc game's .m3u stands for its discs: `Game (Disc 1).chd` goes behind `Game.m3u` (same title once
            // tags are dropped); `Game - Other.chd` is another game and stays
            val playlists = files.filter { it.name.endsWith(".m3u", ignoreCase = true) }.map { Emulation.titleOf(it.name).lowercase() }.toSet()
            val kept = files.filter { file ->
                file.name.endsWith(".m3u", ignoreCase = true) || Emulation.titleOf(file.name).lowercase() !in playlists
            }
            if (depth >= MAX_DEPTH) return kept
            return kept + children.filter { it.isDirectory }.flatMap { collect(listing, it.id, system, depth + 1) }
        }

        /** The library entry for one ROM: it plays in [Emulation.resolveEmulator]'s pick from [choices]. */
        fun entry(
            system: EmuSystem,
            documentId: String,
            fileName: String,
            documentUri: String,
            choices: EmulatorChoices,
            isInstalled: (String) -> Boolean,
        ): DiscoveredGame {
            val id = GameIds.rom(system.id, documentId)
            val emulator = Emulation.resolveEmulator(system, isInstalled, choices.games[id], choices.systems[system.id], fileName)
            return DiscoveredGame(
                id = id,
                title = Emulation.titleOf(fileName),
                packageName = emulator?.packageName.orEmpty(),
                componentClass = null,
                source = GameSource.EMULATION,
                launchExtras = buildMap {
                    put(Emulation.EXTRA_SYSTEM, system.id)
                    put(Emulation.EXTRA_DOCUMENT_ID, documentId)
                    put(Emulation.EXTRA_DOCUMENT_URI, documentUri)
                    emulator?.let { put(Emulation.EXTRA_EMULATOR, it.packageName) }
                    if (emulator is EmulatorLaunch.RetroArch) {
                        Emulation.resolveCore(system, choices.gameCores[id], choices.systemCores[system.id])?.let { put(Emulation.EXTRA_CORE, it) }
                    }
                },
                // no emulator for it yet: Play says which one to install
                installState = if (emulator != null) InstallState.INSTALLED else InstallState.UNKNOWN,
            )
        }
        private const val MAX_DEPTH = 2
    }
}
