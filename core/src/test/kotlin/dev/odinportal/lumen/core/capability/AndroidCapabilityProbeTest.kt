package dev.odinportal.lumen.core.capability

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import dev.odinportal.lumen.core.library.Integrations
import dev.odinportal.lumen.core.session.UsageAccess
import dev.odinportal.lumen.privileged.DeviceSnapshot
import dev.odinportal.lumen.privileged.PrivilegedGateway
import dev.odinportal.lumen.privileged.PrivilegedState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * System status on any brand of handheld: the device tuners (PULSE, ClusterTune) are listed only where installed, and a
 * device without AYN's PServer reports Tier 0 without failing.
 */
@RunWith(RobolectricTestRunner::class)
class AndroidCapabilityProbeTest {
    private object NoBackend : PrivilegedGateway {
        override val state: StateFlow<PrivilegedState> = MutableStateFlow(PrivilegedState.NotInstalled)
        override fun start() = Unit
        override fun requestPermission() = Unit
        override suspend fun readSnapshot(): DeviceSnapshot? = null
        override fun stop() = Unit
    }

    private val noUsage = object : UsageAccess {
        override fun isGranted() = false
        override fun foregroundMillis(packageName: String, fromMillis: Long, toMillis: Long): Long? = null
    }

    private fun install(packageName: String) {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).installPackage(
            PackageInfo().apply {
                this.packageName = packageName
                versionName = "1.0"
                applicationInfo = ApplicationInfo().apply { this.packageName = packageName }
            },
        )
    }

    private fun probe(): CapabilityReport = runBlocking {
        AndroidCapabilityProbe(RuntimeEnvironment.getApplication(), NoBackend, noUsage).probe()
    }

    @Test
    fun onAnotherBrandTheTunersAreNotListed() {
        val ids = probe().items.map { it.id }
        assertFalse(AndroidCapabilityProbe.ID_PULSE in ids)
        assertFalse(AndroidCapabilityProbe.ID_CLUSTERTUNE in ids)
        assertFalse(AndroidCapabilityProbe.ID_TUNER_CONFLICT in ids)
        // the game sources stay: installing one is the player's choice on any device
        assertTrue(AndroidCapabilityProbe.ID_GAMENATIVE in ids)
        assertEquals(CapabilityStatus.UNAVAILABLE, probe().items.single { it.id == AndroidCapabilityProbe.ID_PRIVILEGED }.status)
    }

    @Test
    fun anInstalledTunerIsListed() {
        install(Integrations.PULSE_PACKAGE)
        val pulse = probe().items.single { it.id == AndroidCapabilityProbe.ID_PULSE }
        assertEquals(CapabilityStatus.AVAILABLE, pulse.status)
        assertFalse(probe().items.any { it.id == AndroidCapabilityProbe.ID_CLUSTERTUNE })
    }

    @Test
    fun bothTunersInstalledStillWarn() {
        install(Integrations.PULSE_PACKAGE)
        install(Integrations.CLUSTERTUNE_PACKAGE)
        assertTrue(probe().items.any { it.id == AndroidCapabilityProbe.ID_TUNER_CONFLICT })
    }
}
