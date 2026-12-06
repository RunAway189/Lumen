package dev.odinportal.lumen.privileged

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** D-4: the one secure-settings write. Lumen's own service is added; nothing else is removed, reordered or added. */
class OwnAccessibilityPolicyTest {
    private val release = "dev.odinportal.lumen.home"
    private val debug = "dev.odinportal.lumen.home.dev"
    private val lumen = "$release/dev.odinportal.lumen.home.launch.GameScreenService"
    private val lumenDebug = "$debug/dev.odinportal.lumen.home.launch.GameScreenService"
    private val odin = "com.odin.gameassistant/com.odin.gameassistant.ForegroundAppMonitorV4Service"

    @Test
    fun theComponentIsLumensOwnPackageAndItsFixedServiceClass() {
        assertEquals(lumen, OwnAccessibilityPolicy.component(release))
        assertEquals(lumenDebug, OwnAccessibilityPolicy.component(debug))
        listOf("", "lumen", "dev.odinportal.lumen.home/x", "dev.odinportal.lumen.home:priv", "a.b;reboot", "com." + "a".repeat(260))
            .forEach { assertNull(it, OwnAccessibilityPolicy.component(it)) }
    }

    @Test
    fun theServiceIsAppendedAfterEveryOtherServiceInTheirOrder() {
        assertEquals("$odin:$lumen", OwnAccessibilityPolicy.withService(odin, lumen))
        val two = "$odin:com.example/com.example.Svc"
        assertEquals("$two:$lumen", OwnAccessibilityPolicy.withService(two, lumen))
        // the debug build adds its own, next to the release build's
        assertEquals("$odin:$lumen:$lumenDebug", OwnAccessibilityPolicy.withService("$odin:$lumen", lumenDebug))
    }

    @Test
    fun anEmptyOrUnsetListGetsOnlyLumen() {
        assertEquals(lumen, OwnAccessibilityPolicy.withService(null, lumen))
        assertEquals(lumen, OwnAccessibilityPolicy.withService("", lumen))
        assertEquals(lumen, OwnAccessibilityPolicy.withService(":", lumen))
        assertEquals("$odin:$lumen", OwnAccessibilityPolicy.withService("$odin:", lumen))
    }

    @Test
    fun aListedServiceIsNotWrittenAgainInEitherForm() {
        assertNull(OwnAccessibilityPolicy.withService("$odin:$lumen", lumen))
        assertNull(OwnAccessibilityPolicy.withService("$lumen:$odin", lumen))
        assertNull(OwnAccessibilityPolicy.withService("$release/.launch.GameScreenService", lumen))
        assertTrue(OwnAccessibilityPolicy.isListed("$odin:$release/.launch.GameScreenService", lumen))
        assertFalse(OwnAccessibilityPolicy.isListed(odin, lumen))
        assertFalse(OwnAccessibilityPolicy.isListed(null, lumen))
        // the release build listed doesn't count for the debug build
        assertFalse(OwnAccessibilityPolicy.isListed("$odin:$lumen", lumenDebug))
        assertFalse(OwnAccessibilityPolicy.isListed("$release/dev.odinportal.lumen.home.launch.GameScreenServiceX", lumen))
    }

    @Test
    fun aListHoldingAnythingButComponentNamesIsLeftAlone() {
        listOf("$odin;reboot", "$odin\n", "$odin $lumen", "a/b,c/d", "\$(id)/x", "$odin|x/y").forEach { list ->
            assertMalformed(list) { OwnAccessibilityPolicy.withService(list, lumen) }
        }
        assertMalformed("too long") { OwnAccessibilityPolicy.withService("a.b/c.D:".repeat(600), lumen) }
    }

    @Test
    fun repliesDecode() {
        assertEquals(AccessibilityEnableResult.Enabled, OwnAccessibilityPolicy.decodeReply(OwnAccessibilityPolicy.REPLY_ENABLED))
        assertEquals(AccessibilityEnableResult.AlreadyOn, OwnAccessibilityPolicy.decodeReply(OwnAccessibilityPolicy.REPLY_ALREADY_ON))
        assertEquals(AccessibilityEnableResult.Refused, OwnAccessibilityPolicy.decodeReply(OwnAccessibilityPolicy.REPLY_REFUSED))
        assertTrue(OwnAccessibilityPolicy.decodeReply(OwnAccessibilityPolicy.REPLY_FAILED) is AccessibilityEnableResult.Failed)
        assertTrue(OwnAccessibilityPolicy.decodeReply(2) is AccessibilityEnableResult.Failed)
        assertTrue(OwnAccessibilityPolicy.decodeReply(-3) is AccessibilityEnableResult.Failed)
    }

    private fun assertMalformed(list: String, block: () -> Unit) {
        try {
            block()
            fail("expected Malformed for '$list'")
        } catch (expected: OwnAccessibilityPolicy.Malformed) {
            return
        }
    }
}
