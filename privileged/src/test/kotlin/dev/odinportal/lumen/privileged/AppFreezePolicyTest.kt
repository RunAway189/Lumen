package dev.odinportal.lumen.privileged

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFreezePolicyTest {
    private val lumen = "dev.odinportal.lumen"

    @Test
    fun ordinaryPackageNamesAreValid() {
        assertTrue(AppFreezePolicy.isValidPackageName("com.retroarch"))
        assertTrue(AppFreezePolicy.isValidPackageName("app.gamenative"))
        assertTrue(AppFreezePolicy.isValidPackageName("com.limelight_x.Game2"))
    }

    @Test
    fun malformedOrInjectedNamesAreInvalid() {
        listOf(
            "",
            "retroarch",
            "com..retroarch",
            ".com.retroarch",
            "com.retroarch.",
            "1com.retroarch",
            "com.1retroarch",
            "com.retro arch",
            "com.retroarch;reboot",
            "com.retroarch && am kill-all",
            "com.retroarch\n",
            "com.retroarch:sub",
            "../proc/self",
            "-p com.retroarch",
            "com." + "a".repeat(AppFreezePolicy.MAX_PACKAGE_LENGTH),
        ).forEach { assertFalse(it, AppFreezePolicy.isValidPackageName(it)) }
    }

    @Test
    fun lumenAndCriticalPackagesAreNeverFrozen() {
        assertFalse(AppFreezePolicy.mayFreeze(lumen, lumen))
        assertFalse(AppFreezePolicy.mayFreeze("$lumen.dev", lumen))
        assertFalse(AppFreezePolicy.mayFreeze("dev.odinportal.lumen", "dev.odinportal.lumen.dev"))
        listOf("android", "com.android.systemui", "com.android.launcher3", "moe.shizuku.privileged.api", "com.google.android.gms")
            .forEach { assertFalse(it, AppFreezePolicy.mayFreeze(it, lumen)) }
        assertTrue(AppFreezePolicy.mayFreeze("com.retroarch", lumen))
        assertTrue(AppFreezePolicy.mayFreeze("dev.odinportal.lumenish", lumen))
    }

    @Test
    fun unfreezeChecksOnlyTheNameAndLumen() {
        assertTrue(AppFreezePolicy.mayUnfreeze("com.android.systemui", lumen))
        assertTrue(AppFreezePolicy.mayUnfreeze("com.retroarch", lumen))
        assertFalse(AppFreezePolicy.mayUnfreeze(lumen, lumen))
        assertFalse(AppFreezePolicy.mayUnfreeze("com.retroarch;id", lumen))
    }

    @Test
    fun onlyOrdinaryAppUidsAreFreezable() {
        assertTrue(AppFreezePolicy.isFreezableApp(isSystem = false, isPersistent = false, uid = 10_234))
        assertTrue(AppFreezePolicy.isFreezableApp(isSystem = false, isPersistent = false, uid = 1_010_234))
        assertFalse(AppFreezePolicy.isFreezableApp(isSystem = true, isPersistent = false, uid = 10_234))
        assertFalse(AppFreezePolicy.isFreezableApp(isSystem = false, isPersistent = true, uid = 10_234))
        assertFalse(AppFreezePolicy.isFreezableApp(isSystem = false, isPersistent = false, uid = 1000))
        assertFalse(AppFreezePolicy.isFreezableApp(isSystem = false, isPersistent = false, uid = CallerPolicy.SHELL_UID))
    }

    @Test
    fun processNameIsTheCmdlineUpToTheFirstNul() {
        assertEquals("com.retroarch", AppFreezePolicy.processName("com.retroarch\u0000\u0000".toByteArray()))
        assertEquals("app.gamenative:xserver", AppFreezePolicy.processName("app.gamenative:xserver".toByteArray()))
        assertEquals("/system/bin/sh", AppFreezePolicy.processName("/system/bin/sh\u0000-c\u0000x".toByteArray()))
    }

    @Test
    fun pidsAreTheOnesOfThePackageAndItsUid() {
        val processes = mapOf(
            900 to ("com.retroarch" to 10_200),
            901 to ("com.retroarch:core" to 10_200),
            902 to ("com.retroarchplus" to 10_200),
            903 to ("com.retroarch" to 10_999),
            904 to ("wine64" to 10_200),
            1 to ("init" to 0),
        )
        assertEquals(listOf(900, 901), AppFreezePolicy.pidsOf(processes, "com.retroarch", 10_200))
        assertEquals(emptyList<Int>(), AppFreezePolicy.pidsOf(processes, "com.other", 10_200))
    }

    @Test
    fun pidsAreCapped() {
        val processes = (1..20).associate { (1000 + it) to ("com.game:p$it" to 10_300) }
        assertEquals(AppFreezePolicy.MAX_PROCESSES, AppFreezePolicy.pidsOf(processes, "com.game", 10_300).size)
    }

    @Test
    fun argvIsFixedAmFreezeWithTheNumericPid() {
        assertEquals(listOf("/system/bin/am", "freeze", "--sticky", "4321"), AppFreezePolicy.argv(4321, freeze = true))
        assertEquals(listOf("/system/bin/am", "unfreeze", "--sticky", "4321"), AppFreezePolicy.argv(4321, freeze = false))
    }

    @Test(expected = IllegalArgumentException::class)
    fun argvRefusesANonPositivePid() {
        AppFreezePolicy.argv(0, freeze = true)
    }

    @Test
    fun repliesDecode() {
        assertEquals(FreezeResult.Done(2), AppFreezePolicy.decodeReply(2))
        assertEquals(FreezeResult.NotRunning, AppFreezePolicy.decodeReply(AppFreezePolicy.REPLY_NOT_RUNNING))
        assertEquals(FreezeResult.Refused, AppFreezePolicy.decodeReply(AppFreezePolicy.REPLY_REFUSED))
        assertTrue(AppFreezePolicy.decodeReply(AppFreezePolicy.REPLY_FAILED) is FreezeResult.Failed)
        assertTrue(AppFreezePolicy.decodeReply(-7) is FreezeResult.Failed)
    }
}
