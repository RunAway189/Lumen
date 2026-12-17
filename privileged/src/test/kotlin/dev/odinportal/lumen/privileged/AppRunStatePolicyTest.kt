package dev.odinportal.lumen.privileged

import dev.odinportal.lumen.privileged.AppRunStatePolicy.TaskPackages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The read-only run-state op (ADR-0019 amendment): its validation, the task and process rules, and its replies. */
class AppRunStatePolicyTest {
    private val lumen = "dev.odinportal.lumen"

    @Test
    fun onlyWellFormedPackageNamesOtherThanLumenAreRead() {
        assertTrue(AppRunStatePolicy.mayRead("com.retroarch", lumen))
        assertTrue(AppRunStatePolicy.mayRead("app.gamenative", lumen))
        assertTrue(AppRunStatePolicy.mayRead("dev.odinportal.lumenish", lumen))
        listOf(
            "",
            "retroarch",
            "com.retroarch;reboot",
            "com.retroarch && ps",
            "com.retroarch\n",
            "com.retroarch:sub",
            "../proc/self",
            "-p com.retroarch",
            "/proc/1/cmdline",
            "com." + "a".repeat(AppFreezePolicy.MAX_PACKAGE_LENGTH),
            lumen,
            "$lumen.dev",
        ).forEach { assertFalse(it, AppRunStatePolicy.mayRead(it, lumen)) }
        assertFalse(AppRunStatePolicy.mayRead("dev.odinportal.lumen", "dev.odinportal.lumen.dev"))
    }

    @Test
    fun onlyAppUidsAreRead() {
        assertTrue(AppRunStatePolicy.isReadableApp(10_113))
        assertTrue(AppRunStatePolicy.isReadableApp(1_010_113))
        assertFalse(AppRunStatePolicy.isReadableApp(1000))
        assertFalse(AppRunStatePolicy.isReadableApp(CallerPolicy.SHELL_UID))
        assertFalse(AppRunStatePolicy.isReadableApp(0))
    }

    @Test
    fun aTaskCountsWhenItsRootTopOrStartingIntentIsThePackage() {
        val tasks = listOf(
            TaskPackages(base = lumen, top = lumen, intent = lumen),
            TaskPackages(base = "com.retroarch", top = "com.retroarch", intent = "com.retroarch"),
            // a game whose root finished: the intent that started the task still names it
            TaskPackages(base = "com.game.main", top = "com.game.main", intent = "com.game.launcher"),
            // a game that opened a browser in its own task
            TaskPackages(base = "com.other", top = "com.android.chrome", intent = "com.other"),
        )
        assertTrue(AppRunStatePolicy.hasTask(tasks, "com.retroarch"))
        assertTrue(AppRunStatePolicy.hasTask(tasks, "com.game.launcher"))
        assertTrue(AppRunStatePolicy.hasTask(tasks, "com.other"))
        assertFalse(AppRunStatePolicy.hasTask(tasks, "app.gamenative"))
        assertFalse(AppRunStatePolicy.hasTask(tasks, "com.retro"))
    }

    @Test
    fun aTaskListWithoutLumensOwnTaskWasFiltered() {
        val filtered = listOf(TaskPackages("com.android.shell", "com.android.shell", null))
        assertFalse(AppRunStatePolicy.tasksVisible(filtered, lumen))
        assertFalse(AppRunStatePolicy.tasksVisible(emptyList(), lumen))
        assertTrue(AppRunStatePolicy.tasksVisible(filtered + TaskPackages(lumen, lumen, lumen), lumen))
        assertTrue(AppRunStatePolicy.tasksVisible(listOf(TaskPackages(null, null, "$lumen.dev")), "$lumen.dev"))
    }

    @Test
    fun processesAreThePackagesOwnOrOtherProcessesUnderItsUid() {
        val processes = mapOf(
            900 to ("app.gamenative" to 10_113),
            901 to ("wine64-preloader" to 10_113),
            902 to ("app.gamenativeplus" to 10_200),
            903 to ("app.gamenative" to 10_999),
            1 to ("init" to 0),
        )
        assertEquals(true to true, AppRunStatePolicy.processFlags(processes, "app.gamenative", 10_113))
        assertEquals(false to false, AppRunStatePolicy.processFlags(processes, "com.retroarch", 10_300))
        assertEquals(true to false, AppRunStatePolicy.processFlags(mapOf(5 to ("com.retroarch:core" to 10_300)), "com.retroarch", 10_300))
        assertEquals(false to false, AppRunStatePolicy.processFlags(mapOf(0 to ("com.retroarch" to 10_300)), "com.retroarch", 10_300))
    }

    /** "Close the game first" with no game open: GameNative reads its own log all the time (user, 2026-12-15). */
    @Test
    fun theLogAnAppReadsIsNoGameOfIts() {
        val idle = mapOf(900 to ("app.gamenative" to 10_113), 901 to ("logcat" to 10_113), 902 to ("/system/bin/logcat" to 10_113))
        assertEquals(true to false, AppRunStatePolicy.processFlags(idle, "app.gamenative", 10_113))
        val playing = idle + (903 to ("wine64-preloader" to 10_113))
        assertEquals(true to true, AppRunStatePolicy.processFlags(playing, "app.gamenative", 10_113))
    }

    @Test
    fun repliesRoundTrip() {
        for (task in listOf(false, true)) {
            for (app in listOf(false, true)) {
                for (child in listOf(false, true)) {
                    val reply = AppRunStatePolicy.encode(task, app, child)
                    assertEquals(RunStateResult.Seen(PackageRunState(task, app, child)), AppRunStatePolicy.decodeReply(reply))
                }
            }
        }
        assertEquals(RunStateResult.Refused, AppRunStatePolicy.decodeReply(AppRunStatePolicy.REPLY_REFUSED))
        assertTrue(AppRunStatePolicy.decodeReply(AppRunStatePolicy.REPLY_FAILED) is RunStateResult.Failed)
        assertTrue(AppRunStatePolicy.decodeReply(8) is RunStateResult.Failed)
        assertTrue(AppRunStatePolicy.decodeReply(-9) is RunStateResult.Failed)
    }

    @Test
    fun taskIdIsTheNewestTaskThatNamesThePackage() {
        val tasks = listOf(
            AppRunStatePolicy.TaskPackages("dev.odinportal.lumen.home", "dev.odinportal.lumen.home", "dev.odinportal.lumen.home", id = 7),
            AppRunStatePolicy.TaskPackages("app.gamenative", "app.gamenative", "app.gamenative", id = 31),
            AppRunStatePolicy.TaskPackages(null, null, "app.gamenative", id = 12),
        )
        assertEquals(31, AppRunStatePolicy.taskIdOf(tasks, "app.gamenative"))
        assertEquals(AppRunStatePolicy.REPLY_NO_TASK, AppRunStatePolicy.taskIdOf(tasks, "com.retroarch"))
        assertEquals(31, AppRunStatePolicy.decodeTaskId(31))
        assertEquals(null, AppRunStatePolicy.decodeTaskId(AppRunStatePolicy.REPLY_NO_TASK))
        assertEquals(null, AppRunStatePolicy.decodeTaskId(AppRunStatePolicy.REPLY_FAILED))
    }
}
