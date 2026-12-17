package dev.odinportal.lumen.privileged

/**
 * What the shell-uid service sees of a package (ADR-0019 amendment): whether the game Lumen started is still open. Only
 * these three facts leave the service, never a pid, a process name or another app's task.
 */
data class PackageRunState(
    /** The package has a task with a live activity: it is still open as far as the player can tell (recents, Back). */
    val hasTask: Boolean,
    /** A process named as the package (or `package:suffix`) runs under the package's uid. */
    val hasAppProcess: Boolean,
    /** Another process runs under the package's uid: a native child, such as GameNative's Wine and Box64. */
    val hasChildProcess: Boolean,
)

/** What a read of a package's run state gave. Only [Seen] says anything about the game. */
sealed interface RunStateResult {
    data class Seen(val state: PackageRunState) : RunStateResult

    /** The package may not be read (bad name, Lumen itself, not an app uid). */
    data object Refused : RunStateResult

    /** No backend can read it now. */
    data class Unavailable(val state: PrivilegedState) : RunStateResult

    data class Failed(val reason: String) : RunStateResult
}

/**
 * The rules for reading whether a package still runs (ADR-0019 amendment). Read-only: the service lists the tasks it may
 * see and the processes in /proc, and replies with three bits. The caller names only a package.
 */
internal object AppRunStatePolicy {
    const val FLAG_TASK = 1
    const val FLAG_APP_PROCESS = 2
    const val FLAG_CHILD_PROCESS = 4
    private const val ALL_FLAGS = FLAG_TASK or FLAG_APP_PROCESS or FLAG_CHILD_PROCESS

    const val REPLY_REFUSED = -1
    const val REPLY_FAILED = -2

    /** [taskIdOf]'s reply when the package has no task. Task ids are positive. */
    const val REPLY_NO_TASK = -3

    /** Enough for every task a handheld keeps; the newest come first. */
    const val MAX_TASKS = 100

    /** A task as the packages it names: its root activity, its top activity and the intent that started it. */
    data class TaskPackages(val base: String?, val top: String?, val intent: String?, val id: Int = 0) {
        fun names(packageName: String): Boolean = base == packageName || top == packageName || intent == packageName
    }

    /** Lumen itself is never read, and the name must be a well-formed package name. */
    fun mayRead(name: String, ownPackage: String): Boolean =
        AppFreezePolicy.isValidPackageName(name) && !AppFreezePolicy.isLumen(name, ownPackage)

    /** Only an app's own uid is read: system uids (and their processes) are never looked at. */
    fun isReadableApp(uid: Int): Boolean = uid % CallerPolicy.PER_USER_RANGE >= CallerPolicy.FIRST_APPLICATION_UID

    /**
     * Whether the task list shows other apps' tasks. Lumen's own task always exists while Lumen asks (its screen does),
     * and Lumen runs under another uid than the service; a list without it means the system filtered the list (no
     * permission to see other apps' tasks), so "no task" would be a false answer.
     */
    fun tasksVisible(tasks: List<TaskPackages>, ownPackage: String): Boolean =
        tasks.any { task -> listOf(task.base, task.top, task.intent).any { it != null && AppFreezePolicy.isLumen(it, ownPackage) } }

    fun hasTask(tasks: List<TaskPackages>, packageName: String): Boolean = tasks.any { it.names(packageName) }

    /** The newest task that names [packageName] (the list is newest first), as a reply: its id, or [REPLY_NO_TASK]. */
    fun taskIdOf(tasks: List<TaskPackages>, packageName: String): Int =
        tasks.firstOrNull { it.names(packageName) && it.id > 0 }?.id ?: REPLY_NO_TASK

    /** A [taskIdOf] reply as the id of the package's task, or null (none, refused, failed, malformed). */
    fun decodeTaskId(reply: Int): Int? = reply.takeIf { it > 0 }

    /**
     * From [processes] (pid to process name and uid): whether the package's own process runs, and whether another
     * process runs under its uid. Pids at or below 0 are ignored, and so is `logcat`: GameNative keeps one running for its
     * own log, and it passed for an open game (user, 2026-12-15).
     */
    fun processFlags(processes: Map<Int, Pair<String, Int>>, packageName: String, packageUid: Int): Pair<Boolean, Boolean> {
        var app = false
        var child = false
        for ((pid, process) in processes) {
            if (pid <= 0 || process.second != packageUid) continue
            when {
                AppFreezePolicy.isProcessOf(process.first, packageName) -> app = true
                process.first.substringAfterLast('/') != LOGCAT -> child = true
            }
        }
        return app to child
    }

    private const val LOGCAT = "logcat"

    fun encode(hasTask: Boolean, hasAppProcess: Boolean, hasChildProcess: Boolean): Int =
        (if (hasTask) FLAG_TASK else 0) or
            (if (hasAppProcess) FLAG_APP_PROCESS else 0) or
            (if (hasChildProcess) FLAG_CHILD_PROCESS else 0)

    fun decodeReply(reply: Int): RunStateResult = when {
        reply >= 0 && reply and ALL_FLAGS.inv() == 0 -> RunStateResult.Seen(
            PackageRunState(
                hasTask = reply and FLAG_TASK != 0,
                hasAppProcess = reply and FLAG_APP_PROCESS != 0,
                hasChildProcess = reply and FLAG_CHILD_PROCESS != 0,
            ),
        )
        reply == REPLY_REFUSED -> RunStateResult.Refused
        reply == REPLY_FAILED -> RunStateResult.Failed("run state could not be read")
        else -> RunStateResult.Failed("unknown reply $reply")
    }
}
