package dev.odinportal.lumen.privileged

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallerPolicyTest {
    private val lumenUid = 10_123
    private val policy = CallerPolicy(lumenUid)
    private val readSnapshotCode = 2
    private val enableAccessibilityCode = android.os.IBinder.FIRST_CALL_TRANSACTION + 7

    @Test
    fun lumenUidMayCallEveryTransaction() {
        assertTrue(policy.isAllowed(lumenUid, 1))
        assertTrue(policy.isAllowed(lumenUid, readSnapshotCode))
        assertTrue(policy.isAllowed(lumenUid, CallerPolicy.DESTROY_TRANSACTION))
    }

    @Test
    fun otherAppsAreRejected() {
        assertFalse(policy.isAllowed(10_124, readSnapshotCode))
        assertFalse(policy.isAllowed(10_124, CallerPolicy.DESTROY_TRANSACTION))
        assertFalse(policy.isAllowed(1_010_123, readSnapshotCode))
    }

    @Test
    fun shizukuServerMayOnlyDestroy() {
        assertTrue(policy.isAllowed(CallerPolicy.SHELL_UID, CallerPolicy.DESTROY_TRANSACTION))
        assertTrue(policy.isAllowed(CallerPolicy.ROOT_UID, CallerPolicy.DESTROY_TRANSACTION))
        assertFalse(policy.isAllowed(CallerPolicy.SHELL_UID, readSnapshotCode))
        assertFalse(policy.isAllowed(CallerPolicy.ROOT_UID, 1))
        assertFalse(policy.isAllowed(1000, CallerPolicy.DESTROY_TRANSACTION))
        // the secure-settings write (D-4) is Lumen's alone
        assertFalse(policy.isAllowed(CallerPolicy.SHELL_UID, enableAccessibilityCode))
        assertFalse(policy.isAllowed(CallerPolicy.ROOT_UID, enableAccessibilityCode))
        assertFalse(policy.isAllowed(10_124, enableAccessibilityCode))
        assertTrue(policy.isAllowed(lumenUid, enableAccessibilityCode))
    }

    @Test
    fun destroyCodeIsTheOneShizukuSendsAndTheStubDispatches() {
        // a mismatch refused Shizuku's destroy, so helpers of dead Lumen processes were never ended
        assertEquals(rikka.shizuku.ShizukuApiConstants.USER_SERVICE_TRANSACTION_destroy, CallerPolicy.DESTROY_TRANSACTION)
        assertEquals(ILumenPrivileged.Stub.TRANSACTION_destroy, CallerPolicy.DESTROY_TRANSACTION)
        assertTrue(policy.isAllowed(CallerPolicy.SHELL_UID, ILumenPrivileged.Stub.TRANSACTION_destroy))
    }

    @Test
    fun attachIsLumensAlone() {
        val attachCode = ILumenPrivileged.Stub.TRANSACTION_attach
        assertTrue(policy.isAllowed(lumenUid, attachCode))
        assertFalse(policy.isAllowed(CallerPolicy.SHELL_UID, attachCode))
        assertFalse(policy.isAllowed(CallerPolicy.ROOT_UID, attachCode))
        assertFalse(policy.isAllowed(10_124, attachCode))
        assertFalse(policy.isAllowed(1000, attachCode))
    }

    @Test
    fun secondaryUserAppUidIsAccepted() {
        val secondaryUserLumen = 1_010_123
        val secondaryPolicy = CallerPolicy(secondaryUserLumen)
        assertTrue(secondaryPolicy.isAllowed(secondaryUserLumen, readSnapshotCode))
        assertFalse(secondaryPolicy.isAllowed(lumenUid, readSnapshotCode))
    }

    @Test(expected = IllegalArgumentException::class)
    fun shellIsNotAValidAppUid() {
        CallerPolicy(CallerPolicy.SHELL_UID)
    }

    @Test(expected = IllegalArgumentException::class)
    fun systemIsNotAValidAppUid() {
        CallerPolicy(1000)
    }
}
