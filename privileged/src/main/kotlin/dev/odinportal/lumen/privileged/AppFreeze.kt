package dev.odinportal.lumen.privileged

/** What a freeze or unfreeze of a game's processes did. Only [Done] means the game is frozen (or unfrozen). */
sealed interface FreezeResult {
    /** [processes] of the package were frozen or unfrozen. */
    data class Done(val processes: Int) : FreezeResult

    /** The package has no running process. */
    data object NotRunning : FreezeResult

    /** The package may not be frozen (bad name, Lumen itself, a system app). */
    data object Refused : FreezeResult

    /** No backend can freeze apps now. */
    data class Unavailable(val state: PrivilegedState) : FreezeResult

    data class Failed(val reason: String) : FreezeResult
}

/**
 * The rules for freezing a game behind Lumen (ADR-0019): the ActivityManager cgroup freezer, `am freeze --sticky <pid>`,
 * as argv. The caller names only a package; the pids are found inside the service, from /proc, and must belong to that
 * package's uid. Lumen itself, system apps and anything not run by an app uid are refused.
 */
internal object AppFreezePolicy {
    const val AM_BINARY = "/system/bin/am"
    const val MAX_PROCESSES = 8
    const val MAX_PACKAGE_LENGTH = 255
    const val COMMAND_TIMEOUT_MILLIS = 2_500L

    /** Reply codes of the AIDL calls; a positive reply is the number of processes acted on. */
    const val REPLY_NOT_RUNNING = 0
    const val REPLY_REFUSED = -1
    const val REPLY_FAILED = -2

    private val packagePattern = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    /** Packages that are never frozen whatever their flags: the system and what keeps Lumen and the device usable. */
    private val neverFrozen = setOf(
        "android",
        "com.android.systemui",
        "com.android.shell",
        "com.android.settings",
        "com.android.phone",
        "com.android.launcher3",
        "com.google.android.gms",
        "moe.shizuku.privileged.api",
    )

    fun isValidPackageName(name: String): Boolean =
        name.length <= MAX_PACKAGE_LENGTH && packagePattern.matches(name)

    /** Whether [name] may be frozen at all; [ownPackage] is Lumen's (its other builds are refused too). */
    fun mayFreeze(name: String, ownPackage: String): Boolean =
        isValidPackageName(name) && name !in neverFrozen && !isLumen(name, ownPackage)

    /** Unfreezing is always safe, so only the name and Lumen itself are checked. */
    fun mayUnfreeze(name: String, ownPackage: String): Boolean =
        isValidPackageName(name) && !isLumen(name, ownPackage)

    /** Whether the app's own flags and uid allow freezing it: an ordinary, non-system app uid. */
    fun isFreezableApp(isSystem: Boolean, isPersistent: Boolean, uid: Int): Boolean =
        !isSystem && !isPersistent && uid % CallerPolicy.PER_USER_RANGE >= CallerPolicy.FIRST_APPLICATION_UID

    /** The process name in a /proc cmdline: everything before the first NUL. */
    fun processName(cmdline: ByteArray): String {
        val end = cmdline.indexOf(0).let { if (it < 0) cmdline.size else it }
        return String(cmdline, 0, end, Charsets.UTF_8).trim()
    }

    /** The package's main process (its name) or one of its own (`name:suffix`). */
    fun isProcessOf(processName: String, packageName: String): Boolean =
        processName == packageName || processName.startsWith("$packageName:")

    /**
     * The pids, from [processes] (pid to process name and uid), that belong to [packageName] run by [packageUid].
     * At most [MAX_PROCESSES], in ascending order.
     */
    fun pidsOf(processes: Map<Int, Pair<String, Int>>, packageName: String, packageUid: Int): List<Int> =
        processes.entries
            .filter { (pid, process) -> pid > 0 && process.second == packageUid && isProcessOf(process.first, packageName) }
            .map { it.key }
            .sorted()
            .take(MAX_PROCESSES)

    fun argv(pid: Int, freeze: Boolean): List<String> {
        require(pid > 0) { "pid must be positive" }
        return listOf(AM_BINARY, if (freeze) "freeze" else "unfreeze", "--sticky", pid.toString())
    }

    fun decodeReply(reply: Int): FreezeResult = when {
        reply > 0 -> FreezeResult.Done(reply)
        reply == REPLY_NOT_RUNNING -> FreezeResult.NotRunning
        reply == REPLY_REFUSED -> FreezeResult.Refused
        reply == REPLY_FAILED -> FreezeResult.Failed("am freeze failed")
        else -> FreezeResult.Failed("unknown reply $reply")
    }

    /** Lumen's own package, or any of its builds. */
    fun isLumen(name: String, ownPackage: String): Boolean =
        name == ownPackage || name.startsWith("$LUMEN_PREFIX.") || name == LUMEN_PREFIX

    private const val LUMEN_PREFIX = "dev.odinportal.lumen"
}
