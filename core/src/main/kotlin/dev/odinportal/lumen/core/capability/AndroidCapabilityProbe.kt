package dev.odinportal.lumen.core.capability

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.provider.Settings
import dev.odinportal.lumen.core.library.Integrations
import dev.odinportal.lumen.core.session.UsageAccess
import dev.odinportal.lumen.privileged.PrivilegedGateway
import dev.odinportal.lumen.privileged.PrivilegedState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One-shot snapshot of Tier 0 capabilities plus the privileged gateway state (ADR-0018). The UI calls
 * [probe] when it needs fresh data (e.g. on resume of the diagnostics screen); nothing polls.
 */
class AndroidCapabilityProbe(
    private val context: Context,
    private val privileged: PrivilegedGateway,
    private val usageAccess: UsageAccess = UsageAccess.create(context),
) : CapabilityProbe {
    override suspend fun probe(): CapabilityReport = withContext(Dispatchers.IO) {
        // a device tuner (PULSE, ClusterTune: AYN handhelds) is listed only where it is installed, not as "Not installed"
        // on every other brand
        val integrations = INTEGRATIONS.filter { !it.onlyWhenInstalled || isInstalled(it.packageName) }.map { integrationItem(it) }
        val pulseInstalled = isInstalled(Integrations.PULSE_PACKAGE)
        val clusterTuneInstalled = isInstalled(Integrations.CLUSTERTUNE_PACKAGE)
        CapabilityReport(
            deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            items = buildList {
                add(deviceItem())
                add(homeRoleItem())
                add(usageAccessItem())
                add(accessibilityItem())
                addAll(integrations)
                tunerConflictItem(pulseInstalled, clusterTuneInstalled)?.let(::add)
                add(privilegedItem(privileged.state.value))
            },
        )
    }

    private data class Integration(
        val id: String,
        val label: String,
        val packageName: String,
        val purpose: String,
        val onlyWhenInstalled: Boolean = false,
    )

    private fun deviceItem() = CapabilityItem(
        id = ID_DEVICE,
        label = "Device",
        status = CapabilityStatus.AVAILABLE,
        detail = "${Build.MANUFACTURER} ${Build.MODEL}, SoC ${Build.SOC_MODEL}, Android ${Build.VERSION.RELEASE} " +
            "(SDK ${Build.VERSION.SDK_INT}), build ${Build.FINGERPRINT}",
    )

    private fun homeRoleItem(): CapabilityItem {
        val roleManager = context.getSystemService(RoleManager::class.java)
        val (status, detail) = when {
            !roleManager.isRoleAvailable(RoleManager.ROLE_HOME) ->
                CapabilityStatus.UNAVAILABLE to "This device does not offer a home app role"
            roleManager.isRoleHeld(RoleManager.ROLE_HOME) ->
                CapabilityStatus.AVAILABLE to "Lumen is the default home app"
            else ->
                CapabilityStatus.DEGRADED to "Lumen is not the default home app; Moonlight shortcut discovery needs it"
        }
        return CapabilityItem(ID_HOME_ROLE, "Default home app", status, detail)
    }

    private fun usageAccessItem(): CapabilityItem =
        if (usageAccess.isGranted()) {
            CapabilityItem(ID_USAGE_ACCESS, "Usage access", CapabilityStatus.AVAILABLE, "Play time uses exact app pause times")
        } else {
            CapabilityItem(
                ID_USAGE_ACCESS,
                "Usage access",
                CapabilityStatus.DEGRADED,
                "Not granted; play time ends when you return to Lumen",
            )
        }

    private fun accessibilityItem(): CapabilityItem {
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty()
            .split(':')
            .mapNotNull { ComponentName.unflattenFromString(it.trim()) }
            .any { it.packageName == context.packageName }
        return if (enabled) {
            CapabilityItem(ID_ACCESSIBILITY, "Accessibility service", CapabilityStatus.AVAILABLE, "Enabled")
        } else {
            CapabilityItem(
                ID_ACCESSIBILITY,
                "Accessibility service",
                CapabilityStatus.UNAVAILABLE,
                "Off (optional); in-game window detection is unavailable",
            )
        }
    }

    private fun integrationItem(integration: Integration): CapabilityItem {
        val version = Integrations.versionName(context.packageManager, integration.packageName)
        val installed = version != null || isInstalled(integration.packageName)
        return CapabilityItem(
            id = integration.id,
            label = integration.label,
            status = if (installed) CapabilityStatus.AVAILABLE else CapabilityStatus.UNAVAILABLE,
            detail = if (installed) {
                "Installed${version?.let { " ($it)" }.orEmpty()}: ${integration.purpose}"
            } else {
                "Not installed"
            },
        )
    }

    private fun tunerConflictItem(pulse: Boolean, clusterTune: Boolean): CapabilityItem? =
        if (pulse && clusterTune) {
            CapabilityItem(
                id = ID_TUNER_CONFLICT,
                label = "Performance tuner conflict",
                status = CapabilityStatus.DEGRADED,
                detail = "PULSE and ClusterTune are both installed. Both control CPU/GPU; keep only one active.",
            )
        } else {
            null
        }

    private fun privilegedItem(state: PrivilegedState): CapabilityItem {
        val (status, detail) = when (state) {
            is PrivilegedState.Connected -> CapabilityStatus.AVAILABLE to
                "Connected via ${state.info.backend} (uid ${state.info.uid}, API ${state.info.apiVersion}); ${tierFor(state.info.backend)}"
            PrivilegedState.Connecting -> CapabilityStatus.UNKNOWN to "Connecting"
            PrivilegedState.NotInstalled -> CapabilityStatus.UNAVAILABLE to
                "No privileged backend; Tier 0 features only"
            PrivilegedState.NotRunning -> CapabilityStatus.UNAVAILABLE to
                "Privileged backend is installed but not running; Tier 0 features only"
            PrivilegedState.PermissionRequired -> CapabilityStatus.DEGRADED to
                "Privileged backend needs permission"
            is PrivilegedState.Failed -> CapabilityStatus.DEGRADED to "Privileged backend failed: ${state.reason}"
        }
        return CapabilityItem(ID_PRIVILEGED, "System controls", status, detail)
    }

    private fun tierFor(backend: String): String = when {
        backend.contains("pserver", ignoreCase = true) -> "Tier 1"
        backend.contains("shizuku", ignoreCase = true) -> "Tier 2"
        else -> "privileged tier"
    }

    private fun isInstalled(packageName: String) = Integrations.isInstalled(context.packageManager, packageName)

    companion object {
        const val ID_DEVICE = "device"
        const val ID_HOME_ROLE = "home_role"
        const val ID_USAGE_ACCESS = "usage_access"
        const val ID_ACCESSIBILITY = "accessibility_service"
        const val ID_GAMENATIVE = "integration_gamenative"
        const val ID_MOONLIGHT = "integration_moonlight"
        const val ID_DROIDDECK = "integration_droiddeck"
        const val ID_PULSE = "integration_pulse"
        const val ID_CLUSTERTUNE = "integration_clustertune"
        const val ID_TUNER_CONFLICT = "tuner_conflict"
        const val ID_PRIVILEGED = "privileged_gateway"

        private val INTEGRATIONS = listOf(
            Integration(ID_GAMENATIVE, "GameNative", Integrations.GAMENATIVE_PACKAGE, "launches PC games"),
            Integration(ID_MOONLIGHT, "Moonlight", Integrations.MOONLIGHT_PACKAGE, "streams games from a PC"),
            Integration(ID_DROIDDECK, "DroidDeck", Integrations.DROIDDECK_PACKAGE, "launches Steam games"),
            Integration(ID_PULSE, "PULSE", Integrations.PULSE_PACKAGE, "manages CPU/GPU performance", onlyWhenInstalled = true),
            Integration(ID_CLUSTERTUNE, "ClusterTune", Integrations.CLUSTERTUNE_PACKAGE, "manages CPU/GPU performance", onlyWhenInstalled = true),
        )
    }
}
