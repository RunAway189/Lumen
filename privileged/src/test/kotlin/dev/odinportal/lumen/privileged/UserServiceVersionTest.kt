package dev.odinportal.lumen.privileged

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UserServiceVersionTest {
    private val installedAt = 1_764_900_000_000L

    @Test
    fun theSameInstallAndApiReuseTheRunningHelper() {
        assertEquals(
            RikkaShizukuBridge.userServiceVersion(1, installedAt, PrivilegedApi.VERSION),
            RikkaShizukuBridge.userServiceVersion(1, installedAt, PrivilegedApi.VERSION),
        )
    }

    @Test
    fun aReinstallWithTheSameVersionCodeReplacesTheHelper() {
        // dev builds all have versionCode 1: the install time tells them apart
        assertNotEquals(
            RikkaShizukuBridge.userServiceVersion(1, installedAt, PrivilegedApi.VERSION),
            RikkaShizukuBridge.userServiceVersion(1, installedAt + 60_000, PrivilegedApi.VERSION),
        )
    }

    @Test
    fun anApiChangeReplacesTheHelper() {
        assertNotEquals(
            RikkaShizukuBridge.userServiceVersion(1, installedAt, PrivilegedApi.VERSION - 1),
            RikkaShizukuBridge.userServiceVersion(1, installedAt, PrivilegedApi.VERSION),
        )
    }

    @Test
    fun theVersionIsNeverNegative() {
        for (code in listOf(1L, Long.MAX_VALUE, Int.MAX_VALUE.toLong() + 7)) {
            for (time in listOf(0L, installedAt, Long.MAX_VALUE, -1L)) {
                assertTrue(RikkaShizukuBridge.userServiceVersion(code, time, PrivilegedApi.VERSION) >= 0)
            }
        }
    }
}
