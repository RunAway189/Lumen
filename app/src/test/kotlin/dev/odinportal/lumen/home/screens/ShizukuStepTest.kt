package dev.odinportal.lumen.home.screens

import dev.odinportal.lumen.privileged.PrivilegedState
import org.junit.Assert.assertEquals
import org.junit.Test

/** The setup check's Shizuku card asks for the next step only (user, 2026-12-05: recommended, never required). */
class ShizukuStepTest {
    @Test
    fun eachStateAsksForItsNextStep() {
        assertEquals(ShizukuStep.GET, shizukuStep(PrivilegedState.NotInstalled))
        assertEquals(ShizukuStep.START, shizukuStep(PrivilegedState.NotRunning))
        assertEquals(ShizukuStep.ALLOW, shizukuStep(PrivilegedState.PermissionRequired))
        assertEquals(ShizukuStep.CONNECT, shizukuStep(PrivilegedState.Failed("dead")))
        assertEquals(ShizukuStep.CONNECT, shizukuStep(PrivilegedState.Connecting))
    }
}
